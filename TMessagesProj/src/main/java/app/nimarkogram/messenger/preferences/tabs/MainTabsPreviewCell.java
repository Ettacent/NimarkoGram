/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of NimarkoGram for Android.
 * It is licensed under GNU GPL v. 2 or later.
 */
package app.nimarkogram.messenger.preferences.tabs;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Point;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.MotionEvent;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.ClipData;
import android.content.Context;
import android.os.Build;
import android.view.DragEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.glass.GlassTabView;
import org.telegram.ui.MainTabsLayout;
import org.telegram.ui.DialogsActivity;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.MainTabsManager;
import me.vkryl.android.animator.BoolAnimator;

public class MainTabsPreviewCell extends ViewGroup {

    private static final long PREVIEW_DURATION = 200;
    private static final long ENTER_DELAY = 96;
    private static final long EXIT_DURATION = 120;

    public GlassTabView[] tabs;

    private final EnumMap<MainTabsManager.TabType, GlassTabView> editorTabs =
            new EnumMap<>(MainTabsManager.TabType.class);
    private final IdentityHashMap<GlassTabView, ObjectAnimator> slotAnimations = new IdentityHashMap<>();
    private int[] slotWidths = new int[0];
    private int[] slotStarts = new int[0];
    private boolean hasExtraTitleHeight;
    private final BoolAnimator titles = new BoolAnimator(0, (id, factor, fraction, animation) -> {
        updateLabelProgress();
        if (hasExtraTitleHeight || factor == 0f) requestLayout();
    }, CubicBezierInterpolator.EASE_OUT, PREVIEW_DURATION);
    private final BoolAnimator newsLabel = new BoolAnimator(0, (id, factor, fraction, animation) ->
            updateLabelProgress(), CubicBezierInterpolator.EASE_OUT, PREVIEW_DURATION);

    private Context boundContext;
    private Theme.ResourcesProvider boundResourceProvider;
    private int boundCurrentAccount = -1;
    private long editorOwner;
    private boolean boundFromSettings;
    private boolean boundShowSearch;

    @Nullable
    private List<MainTabsManager.Tab> sourceTabs;

    private MainTabsManager.TabType[] tabTypes;

    @Nullable private Runnable onReorderCommitted;
    public void setOnReorderCommitted(@Nullable Runnable r) { this.onReorderCommitted = r; }

    private static final View.DragShadowBuilder EMPTY_DRAG_SHADOW = new View.DragShadowBuilder() {
        @Override public void onProvideShadowMetrics(Point size, Point touch) {
            size.set(1, 1);
            touch.set(0, 0);
        }

        @Override public void onDrawShadow(Canvas canvas) { }
    };

    private static final class TabDrag {
        final int index;
        final GlassTabView tab;
        final float fingerX;
        final Drawable baseBackground;
        final GradientDrawable highlight;
        boolean started;
        boolean inside;
        boolean returning;
        boolean settlingToSlot;
        float lift;
        float pointerX;
        @Nullable ValueAnimator animator;

        TabDrag(int index, GlassTabView tab, float fingerX, GradientDrawable highlight) {
            this.index = index;
            this.tab = tab;
            this.fingerX = fingerX;
            this.highlight = highlight;
            pointerX = tab.getX() + fingerX;
            baseBackground = tab.getBackground();
        }
    }

    @Nullable private TabDrag drag;
    @Nullable private View pressedTab;
    private float pressedX;

    private boolean editMode;

    public MainTabsPreviewCell(Context context) {
        super(context);
        setWillNotDraw(false);
        setClipChildren(false);
    }

    public void setEditMode(boolean editMode) {
        if (this.editMode == editMode) return;
        invalidateActiveDrag();
        this.editMode = editMode;
        if (boundContext != null) {
            if (sourceTabs != null) {
                clearEditorTabs();
                rebuildFromSource(false);
            }
            applyBackground();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        int height = dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);

        if (tabs != null && tabs.length > 0) {
            int count = tabs.length;
            if (slotWidths.length != count) {
                slotWidths = new int[count];
                slotStarts = new int[count];
            }
            boolean search = tabTypes[count - 1] == MainTabsManager.TabType.SEARCH;
            int mainCount = search ? count - 1 : count;
            int searchWidth = search ? Math.min(width, dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS)) : 0;
            int overlap = search ? dp(DialogsActivity.MAIN_TABS_MARGIN) : 0;
            int inset = dp(DialogsActivity.MAIN_TABS_MARGIN + 4);
            int mainWidth = Math.min(MainTabsLayout.navigationMaxWidth(),
                    Math.max(0, width - searchWidth + overlap - (search ? dp(2) * 2 : 0)));
            int left = (width - mainWidth - searchWidth + overlap) / 2;
            int available = Math.max(0, mainWidth - 2 * inset);
            boolean organizer = editMode && sourceTabs != null;
            float size = organizer ? MainTabsLayout.fitOrganizer(tabs, mainCount, available, slotWidths)
                    : MainTabsLayout.fitNavigation(tabs, mainCount, available, slotWidths);
            if (!AppConfig.showMainTabsTitle && (!organizer || titles.getFloatValue() <= 0f)) {
                int remaining = available;
                for (int i = 0; i < mainCount; i++) {
                    slotWidths[i] = remaining / (mainCount - i);
                    remaining -= slotWidths[i];
                }
            }
            int next = left + inset;
            int heightWithTitles = height;
            for (int i = 0; i < mainCount; i++) {
                GlassTabView tab = tabs[i];
                slotStarts[i] = next;
                next += slotWidths[i];
                if (organizer) {
                    tab.setOrganizerTextSize(size);
                    heightWithTitles = Math.max(heightWithTitles, inset * 2 + tab.measureOrganizerTitleBottom(slotWidths[i]));
                } else {
                    tab.setTextSizeDp(size);
                }
            }
            hasExtraTitleHeight = heightWithTitles > height;
            height += Math.round((heightWithTitles - height) * titles.getFloatValue());
            if (search) {
                slotStarts[mainCount] = left + mainWidth - overlap;
                slotWidths[mainCount] = searchWidth;
            }
            for (int i = 0; i < count; i++) {
                int h = i == mainCount ? searchWidth : Math.max(0, height - 2 * inset);
                tabs[i].measure(MeasureSpec.makeMeasureSpec(slotWidths[i], MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
            }
        }

        setMeasuredDimension(width, height);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (tabs == null || tabs.length == 0) return;
        if (slotWidths.length != tabs.length) return;
        final boolean animate = canAnimatePreview();
        for (int i = 0; i < tabs.length; i++) {
            GlassTabView tab = tabs[i];
            int tabWidth = slotWidths[i];
            int x = LocaleController.isRTL ? r - l - slotStarts[i] - tabWidth : slotStarts[i];
            int vPad = (b - t - tab.getMeasuredHeight()) / 2;
            final float oldCenter = tab.getLeft() + tab.getWidth() / 2f;
            final float newCenter = x + tabWidth / 2f;
            final float oldVisualCenter = oldCenter + tab.getTranslationX();
            final boolean wasLaidOut = tab.isLaidOut();
            tab.layout(x, vPad, x + tabWidth, vPad + tab.getMeasuredHeight());
            if (drag != null && drag.tab == tab && !drag.returning) {
                if (drag.inside) positionDraggedTab(drag);
            } else if (animate && wasLaidOut && (oldCenter != newCenter
                    || (oldVisualCenter != newCenter && !slotAnimations.containsKey(tab)))) {
                slideToSlot(tab, oldVisualCenter - newCenter);
            } else if (!animate) {
                cancelSlotAnimation(tab);
                tab.setTranslationX(0f);
            }
        }
    }

    private boolean canAnimatePreview() {
        return editMode && isAttachedToWindow() && isLaidOut() && isShown() && ContentPageMotion.enabled();
    }

    private void slideToSlot(GlassTabView tab, float offset) {
        cancelSlotAnimation(tab);
        tab.setTranslationX(offset);
        if (offset == 0f) return;
        ObjectAnimator animator = ObjectAnimator.ofFloat(tab, View.TRANSLATION_X, offset, 0f);
        slotAnimations.put(tab, animator);
        animator.setDuration(PREVIEW_DURATION);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        animator.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (slotAnimations.get(tab) == animation) slotAnimations.remove(tab);
            }
        });
        animator.start();
    }

    private void cancelSlotAnimation(GlassTabView tab) {
        ObjectAnimator animation = slotAnimations.remove(tab);
        if (animation != null) animation.cancel();
    }


    public void setTabs(
            Context context,
            Theme.ResourcesProvider resourceProvider,
            int currentAccount,
            boolean fromSettings,
            boolean showSearch
    ) {
        invalidateActiveDrag();
        clearEditorTabs();
        this.boundContext = context;
        this.boundResourceProvider = resourceProvider;
        this.boundCurrentAccount = currentAccount < 0 ? UserConfig.selectedAccount : currentAccount;
        this.boundFromSettings = fromSettings;
        this.boundShowSearch = showSearch;
        this.sourceTabs = null;

        rebuildReadOnlyPreview();
        applyBackground();
        requestLayout();
        invalidate();
    }

    public void setTabs(Context context, Theme.ResourcesProvider resourceProvider) {
        setTabs(context, resourceProvider, UserConfig.selectedAccount, true, false);
    }

    public void setTabs(
            Context context,
            Theme.ResourcesProvider resourceProvider,
            List<MainTabsManager.Tab> source
    ) {
        setTabs(context, resourceProvider, UserConfig.selectedAccount, source);
    }

    public void setTabs(Context context, Theme.ResourcesProvider resourceProvider, int account, List<MainTabsManager.Tab> source) {
        invalidateActiveDrag();
        clearEditorTabs();
        this.boundContext = context;
        this.boundResourceProvider = resourceProvider;
        this.boundCurrentAccount = account;
        this.editorOwner = UserConfig.getInstance(account).getClientUserId();
        this.boundFromSettings = true;
        this.boundShowSearch = AppConfig.showSearchInTabs;
        this.sourceTabs = source;

        rebuildFromSource(false);
        applyBackground();
    }

    public void refresh() {
        boundShowSearch = AppConfig.showSearchInTabs;
        if (sourceTabs != null) {
            rebuildFromSource(canAnimatePreview());
        } else {
            rebuildReadOnlyPreview();
            applyBackground();
        }
    }

    private void clearEditorTabs() {
        for (GlassTabView tab : editorTabs.values()) {
            tab.animate().cancel();
            cancelSlotAnimation(tab);
        }
        editorTabs.clear();
        removeAllViews();
        tabs = null;
        tabTypes = null;
    }


    private void rebuildReadOnlyPreview() {
        removeAllViews();
        List<MainTabsManager.Tab> enabled = MainTabsManager.INSTANCE.getEnabledTabsForAccount(boundCurrentAccount);
        int count = enabled.size() + (boundShowSearch ? 1 : 0);
        tabs = new GlassTabView[count];
        tabTypes = new MainTabsManager.TabType[count];
        for (int i = 0; i < count; i++) {
            MainTabsManager.TabType type = i < enabled.size()
                    ? enabled.get(i).getType() : MainTabsManager.TabType.SEARCH;
            GlassTabView tab = MainTabsManager.INSTANCE.createTabView(
                    boundContext, boundResourceProvider, boundCurrentAccount, type, boundFromSettings, boundShowSearch);
            tab.setTitleVisible(type != MainTabsManager.TabType.SEARCH && AppConfig.showMainTabsTitle);
            tab.setClickable(false);
            tab.setFocusable(false);
            tabs[i] = tab;
            tabTypes[i] = type;
            addView(tab, new ViewGroup.LayoutParams(0, 0));
        }
    }

    private void rebuildFromSource(boolean animate) {
        if (sourceTabs.isEmpty()) {
            invalidateActiveDrag();
            clearEditorTabs();
            rebuildReadOnlyPreview();
            return;
        }
        if (editorTabs.isEmpty() && getChildCount() != 0) clearEditorTabs();
        final ArrayList<MainTabsManager.Tab> visible = new ArrayList<>();
        for (MainTabsManager.Tab entry : sourceTabs) {
            final MainTabsManager.TabType type = entry.getType();
            if (type == MainTabsManager.TabType.SEARCH) continue;
            if (type == MainTabsManager.TabType.NEWS && !MainTabsManager.INSTANCE.hasNewsSource(boundCurrentAccount)) continue;
            visible.add(entry);
        }
        if (boundShowSearch) visible.add(new MainTabsManager.Tab(MainTabsManager.TabType.SEARCH, true));

        final MainTabsManager.TabType[] previousTypes = tabTypes;
        final MainTabsManager.TabType[] nextTypes = new MainTabsManager.TabType[visible.size()];
        for (int i = 0; i < visible.size(); i++) nextTypes[i] = visible.get(i).getType();
        final boolean structureChanged = !Arrays.equals(previousTypes, nextTypes);
        if (structureChanged) {
            if (drag == null || !drag.settlingToSlot) invalidateActiveDrag();
            tabs = new GlassTabView[nextTypes.length];
            tabTypes = nextTypes;
        }

        if (titles.getValue() != AppConfig.showMainTabsTitle) requestLayout();
        titles.setValue(AppConfig.showMainTabsTitle, animate);
        newsLabel.setValue(MainTabsManager.INSTANCE.isNewsModeSelected(boundCurrentAccount), animate);
        for (int i = 0; i < visible.size(); i++) {
            final MainTabsManager.Tab entry = visible.get(i);
            final MainTabsManager.TabType type = entry.getType();
            GlassTabView tab = editorTabs.get(type);
            final boolean entering = indexOfType(previousTypes, type) < 0 || tab == null;
            if (tab == null) {
                tab = createEditorTab(type);
                if (animate) {
                    tab.setAlpha(0f);
                    tab.setVisibility(INVISIBLE);
                }
            }
            tabs[i] = tab;
            if (entering) configureInput(tab, type, true);
            if (editMode) {
                if (type != MainTabsManager.TabType.SEARCH) tab.setOrganizerLabelProgress(titles.getFloatValue(), newsLabel.getFloatValue());
            } else {
                if (type == MainTabsManager.TabType.NEWS || type == MainTabsManager.TabType.FEED) {
                    tab.setText(LocaleController.getString(newsLabel.getValue() ? R.string.NM_BT_News : R.string.NM_BT_Feed));
                }
                tab.setTitleVisible(type != MainTabsManager.TabType.SEARCH && AppConfig.showMainTabsTitle);
            }
            tab.updateColors();
            final boolean enabled = isFixed(type) || entry.enabled;
            if (entering || tab.isSelected() != enabled || !animate) fadeTab(tab, enabled ? 1f : .4f, animate, null);
            updateAccessibility(tab, type, enabled);
        }

        for (MainTabsManager.TabType type : MainTabsManager.TabType.values()) {
            final GlassTabView tab = editorTabs.get(type);
            if (tab == null || indexOfType(tabTypes, type) >= 0) continue;
            if (indexOfType(previousTypes, type) >= 0) {
                cancelSlotAnimation(tab);
                configureInput(tab, type, false);
                fadeTab(tab, 0f, animate, () -> removeExitedTab(type, tab));
            } else if (!animate) {
                removeExitedTab(type, tab);
            }
        }
        if (structureChanged) {
            for (GlassTabView tab : tabs) bringChildToFront(tab);
            requestLayout();
        }
    }

    private GlassTabView createEditorTab(MainTabsManager.TabType type) {
        final GlassTabView tab = MainTabsManager.INSTANCE.createTabView(
                boundContext, boundResourceProvider, boundCurrentAccount, type, boundFromSettings, boundShowSearch);
        editorTabs.put(type, tab);
        if (editMode) {
            if (type == MainTabsManager.TabType.SEARCH) tab.setTitleVisible(false);
            if (type == MainTabsManager.TabType.NEWS || type == MainTabsManager.TabType.FEED) {
                tab.setSourceLabels(LocaleController.getString(R.string.NM_BT_Feed),
                        LocaleController.getString(R.string.NM_BT_News));
            }
            if (type != MainTabsManager.TabType.SEARCH) tab.configureOrganizerTitle();
        }
        bindEditorListeners(tab, type);
        addView(tab, new ViewGroup.LayoutParams(0, 0));
        return tab;
    }

    private void updateLabelProgress() {
        if (!editMode) return;
        GlassTabView search = editorTabs.get(MainTabsManager.TabType.SEARCH);
        for (GlassTabView tab : editorTabs.values()) {
            if (tab == search) continue;
            tab.setOrganizerLabelProgress(titles.getFloatValue(), newsLabel.getFloatValue());
        }
    }

    private void fadeTab(GlassTabView tab, float alpha, boolean animate, @Nullable Runnable end) {
        tab.animate().cancel();
        if (animate && tab.getAlpha() != alpha) {
            final boolean entering = tab.getVisibility() == INVISIBLE;
            final long delay = entering ? ENTER_DELAY : 0;
            tab.animate().alpha(alpha).setStartDelay(delay)
                    .setDuration(alpha == 0f ? EXIT_DURATION : PREVIEW_DURATION - delay)
                    .setInterpolator(CubicBezierInterpolator.EASE_OUT)
                    .withStartAction(entering ? () -> tab.setVisibility(VISIBLE) : null).withEndAction(end).start();
        } else {
            if (alpha > 0f) tab.setVisibility(VISIBLE);
            tab.setAlpha(alpha);
            if (end != null) end.run();
        }
    }

    private void removeExitedTab(MainTabsManager.TabType type, GlassTabView tab) {
        if (indexOfType(tabTypes, type) >= 0 || editorTabs.get(type) != tab) return;
        tab.animate().cancel();
        editorTabs.remove(type);
        removeView(tab);
    }

    private static int indexOfType(MainTabsManager.TabType[] types, MainTabsManager.TabType type) {
        if (types != null) {
            for (int i = 0; i < types.length; i++) {
                if (types[i] == type) return i;
            }
        }
        return -1;
    }

    private static boolean isFixed(MainTabsManager.TabType type) {
        return type == MainTabsManager.TabType.CHATS || type == MainTabsManager.TabType.SEARCH;
    }

    private void configureInput(GlassTabView tab, MainTabsManager.TabType type, boolean present) {
        if (!present) {
            if (pressedTab == tab) pressedTab = null;
            tab.cancelPendingInputEvents();
            tab.setPressed(false);
            tab.clearFocus();
        }
        tab.setEnabled(present);
        tab.setClickable(present && !isFixed(type));
        tab.setLongClickable(present && type != MainTabsManager.TabType.SEARCH);
        tab.setFocusable(present);
        tab.setImportantForAccessibility(present ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    private void bindEditorListeners(GlassTabView tab, MainTabsManager.TabType type) {
        if (!isFixed(type)) tab.setOnClickListener(v -> onTabClicked(type, tab));
        if (type != MainTabsManager.TabType.SEARCH) {
            tab.setOnLongClickListener(v -> onTabLongClicked(indexOfType(tabTypes, type), tab));
        }
        tab.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN || !(event.isCtrlPressed() || event.isAltPressed())) return false;
            final int index = indexOfType(tabTypes, type);
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return moveVisual(index, -1);
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return moveVisual(index, 1);
            return false;
        });
        tab.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                final int index = indexOfType(tabTypes, type);
                if (index < 0) return;
                if (!isFixed(type)) {
                    info.setCheckable(true);
                    info.setChecked(tab.isSelected());
                }
                if (canMoveVisual(index, -1)) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            R.id.acc_action_move_left, LocaleController.getString(R.string.NM_BT_MoveLeft)));
                }
                if (canMoveVisual(index, 1)) {
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
                            R.id.acc_action_move_right, LocaleController.getString(R.string.NM_BT_MoveRight)));
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (editorTabs.get(type) != tab || indexOfType(tabTypes, type) < 0) return false;
                if (action == R.id.acc_action_move_left) return moveVisual(indexOfType(tabTypes, type), -1);
                if (action == R.id.acc_action_move_right) return moveVisual(indexOfType(tabTypes, type), 1);
                return super.performAccessibilityAction(host, action, args);
            }
        });
        tab.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                pressedTab = v;
                pressedX = event.getX();
                ViewParent parent = getParent();
                while (parent != null) {
                    parent.requestDisallowInterceptTouchEvent(true);
                    parent = parent.getParent();
                }
            } else if (pressedTab == v && (event.getActionMasked() == MotionEvent.ACTION_UP
                    || event.getActionMasked() == MotionEvent.ACTION_CANCEL)) {
                pressedTab = null;
            }
            return false;
        });
    }

    private void applyBackground() {
        if (editMode) {
            setBackground(null);
            return;
        }
        setBackground(Theme.createRoundRectDrawable(
                dp(DialogsActivity.MAIN_TABS_HEIGHT / 2f),
                Theme.getColor(Theme.key_chat_messagePanelBackground, boundResourceProvider)));
    }


    private void onTabClicked(MainTabsManager.TabType type, GlassTabView tab) {
        if (sourceTabs == null || editorTabs.get(type) != tab || indexOfType(tabTypes, type) < 0 || !isEditorOwner()) return;
        for (MainTabsManager.Tab entry : sourceTabs) {
            if (entry.getType() != type) continue;
            entry.enabled = !entry.enabled;
            fadeTab(tab, entry.enabled ? 1f : .4f, canAnimatePreview(), null);
            updateAccessibility(tab, type, entry.enabled);
            MainTabsManager.INSTANCE.saveTabsForAccount(boundCurrentAccount, sourceTabs);
            if (onReorderCommitted != null) onReorderCommitted.run();
            return;
        }
    }

    private boolean onTabLongClicked(int index, GlassTabView tab) {
        final boolean holding = pressedTab == tab;
        return startDrag(index, tab) || holding;
    }

    public void releaseEditor() {
        invalidateActiveDrag();
        cancelPendingInputEvents();
        onReorderCommitted = null;
        sourceTabs = null;
    }

    private boolean isEditorOwner() {
        return sourceTabs != null && AppConfig.showMainTabs && boundCurrentAccount == UserConfig.selectedAccount
                && editorOwner == UserConfig.getInstance(boundCurrentAccount).getClientUserId();
    }

    private boolean startDrag(int index, GlassTabView child) {
        if (sourceTabs == null || tabs == null || index < 0 || index >= tabs.length
                || tabs[index] != child || !isEditorOwner() || child.getWidth() == 0 || child.getHeight() == 0) {
            return false;
        }
        final float fingerX = pressedTab == child ? pressedX : child.getWidth() / 2f;
        invalidateActiveDrag();
        final GradientDrawable highlight = new GradientDrawable();
        highlight.setColor(ColorUtils.blendARGB(
                Theme.getColor(Theme.key_windowBackgroundWhite, boundResourceProvider),
                Theme.getColor(Theme.key_glass_tabSelected, boundResourceProvider), .10f));
        highlight.setCornerRadius(Math.min(child.getWidth(), child.getHeight()) / 2f);
        highlight.setAlpha(0);
        drag = new TabDrag(index, child, fingerX, highlight);
        final ClipData clip = ClipData.newPlainText("index", String.valueOf(index));
        boolean accepted = false;
        try {
            accepted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    ? child.startDragAndDrop(clip, EMPTY_DRAG_SHADOW, drag, 0)
                    : child.startDrag(clip, EMPTY_DRAG_SHADOW, drag, 0);
            return accepted;
        } catch (RuntimeException unavailable) {
            return false;
        } finally {
            if (!accepted) invalidateActiveDrag();
        }
    }

    @Override
    public boolean onDragEvent(DragEvent event) {
        final TabDrag current = drag;
        if (current == null || event.getLocalState() != current || current.returning) return false;
        final int action = event.getAction();
        if (!current.started && action != DragEvent.ACTION_DRAG_STARTED) return false;
        if (!isEditorOwner()) {
            invalidateActiveDrag();
            return false;
        }
        switch (action) {
            case DragEvent.ACTION_DRAG_STARTED:
                if (current.started) return true;
                cancelSlotAnimation(current.tab);
                current.pointerX = current.tab.getX() + current.fingerX;
                current.started = current.inside = true;
                current.tab.setBackground(current.highlight);
                animateLift(current, false);
                return true;
            case DragEvent.ACTION_DRAG_ENTERED:
                if (!current.inside) {
                    current.inside = true;
                    current.pointerX = current.tab.getX() + current.fingerX;
                    animateLift(current, false);
                }
                return true;
            case DragEvent.ACTION_DRAG_EXITED:
                if (current.inside) {
                    current.inside = false;
                    animateLift(current, false);
                }
                return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                current.pointerX = event.getX();
                positionDraggedTab(current);
                return true;
            case DragEvent.ACTION_DROP:
                final int target = resolveTargetIndex(event.getX());
                if (current.index != target) reorder(current.index, target, true);
                return true;
            case DragEvent.ACTION_DRAG_ENDED:
                if (current.started) animateLift(current, true);
                else invalidateActiveDrag();
                return true;
            default:
                return true;
        }
    }

    private void animateLift(TabDrag current, boolean returning) {
        if (current.animator != null) current.animator.cancel();
        current.returning = returning;
        final float from = current.lift;
        final float target = current.inside && !returning ? 1f : 0f;
        final float startX = current.tab.getTranslationX();
        if (!ContentPageMotion.enabled()) {
            if (returning) {
                invalidateActiveDrag();
            } else {
                applyLift(current, target);
                if (target == 0f) current.tab.setTranslationX(0f);
            }
            return;
        }
        final ValueAnimator animation = ValueAnimator.ofFloat(0f, 1f);
        current.animator = animation;
        animation.setDuration(target == 0f ? 160 : 180);
        animation.setInterpolator(CubicBezierInterpolator.EASE_OUT);
        animation.addUpdateListener(value -> {
            if (drag != current) return;
            final float progress = (float) value.getAnimatedValue();
            applyLift(current, from + (target - from) * progress);
            if (target == 0f && !current.settlingToSlot) current.tab.setTranslationX(startX * (1f - progress));
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) {
                if (drag != current || current.animator != animator) return;
                current.animator = null;
                if (returning) invalidateActiveDrag();
            }
        });
        animation.start();
    }

    private void applyLift(TabDrag current, float lift) {
        current.lift = lift;
        current.highlight.setAlpha(Math.round(255f * lift));
        current.tab.setElevation(dp(6) * lift);
        current.tab.setTranslationY(lift == 0f ? 0f : -dp(3) * lift);
        current.tab.setScaleX(1f + .05f * lift);
        current.tab.setScaleY(1f + .05f * lift);
        if (current.inside && !current.returning) positionDraggedTab(current);
    }

    private void positionDraggedTab(TabDrag current) {
        final View tab = current.tab;
        final float scale = tab.getScaleX();
        final float overhang = tab.getPivotX() * (scale - 1f);
        final float left = Math.max(0f, Math.min(getWidth() - tab.getWidth() * scale,
                current.pointerX - current.fingerX * scale));
        tab.setTranslationX(left + overhang - tab.getLeft());
    }

    private void invalidateActiveDrag() {
        final TabDrag current = drag;
        drag = null;
        pressedTab = null;
        if (current == null) return;
        if (current.animator != null) current.animator.cancel();
        if (!current.started) return;
        current.tab.setBackground(current.baseBackground);
        current.tab.setElevation(0f);
        if (!current.settlingToSlot) current.tab.setTranslationX(0f);
        current.tab.setTranslationY(0f);
        current.tab.setScaleX(1f);
        current.tab.setScaleY(1f);
        current.tab.setPressed(false);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && drag != null && drag.returning) {
            invalidateActiveDrag();
        }
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        invalidateActiveDrag();
        titles.setValue(titles.getValue(), false);
        newsLabel.setValue(newsLabel.getValue(), false);
        for (MainTabsManager.TabType type : MainTabsManager.TabType.values()) {
            GlassTabView tab = editorTabs.get(type);
            if (tab == null) continue;
            cancelSlotAnimation(tab);
            tab.setTranslationX(0f);
            if (indexOfType(tabTypes, type) < 0) {
                removeExitedTab(type, tab);
            } else {
                fadeTab(tab, tab.isSelected() ? 1f : .4f, false, null);
            }
        }
        super.onDetachedFromWindow();
    }

    private int resolveTargetIndex(float x) {
        int nearest = 0;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < tabs.length; i++) {
            View child = tabs[i];
            if (x >= child.getLeft() && x < child.getRight()) return i;
            float d = Math.abs(x - (child.getLeft() + child.getRight()) / 2f);
            if (d < distance) { distance = d; nearest = i; }
        }
        return nearest;
    }

    private void updateAccessibility(GlassTabView tab, MainTabsManager.TabType type, boolean enabled) {
        int title;
        switch (type) {
            case PROFILE: title = R.string.MainTabsProfile; break;
            case SETTINGS: title = R.string.Settings; break;
            case SEARCH: title = R.string.Search; break;
            case FEED:
            case NEWS: title = MainTabsManager.INSTANCE.isNewsModeSelected(boundCurrentAccount)
                    ? R.string.NM_BT_News : R.string.NM_BT_Feed; break;
            default: title = R.string.MainTabsChats; break;
        }
        if (tab.isSelected() != enabled) tab.setSelected(enabled);
        String description = LocaleController.getString(title) + ", "
                + LocaleController.getString(enabled ? R.string.NM_BT_TabEnabled : R.string.NM_BT_TabDisabled);
        if (!TextUtils.equals(tab.getContentDescription(), description)) tab.setContentDescription(description);
    }

    private boolean canMoveVisual(int index, int physicalDirection) {
        if (tabTypes == null || index < 0 || index >= tabTypes.length
                || tabTypes[index] == MainTabsManager.TabType.SEARCH) return false;
        int logicalDirection = LocaleController.isRTL ? -physicalDirection : physicalDirection;
        int target = index + logicalDirection;
        return target >= 0 && target < tabTypes.length
                && tabTypes[target] != MainTabsManager.TabType.SEARCH;
    }

    private boolean moveVisual(int index, int physicalDirection) {
        if (!isEditorOwner() || !canMoveVisual(index, physicalDirection)) return false;
        int logicalDirection = LocaleController.isRTL ? -physicalDirection : physicalDirection;
        reorder(index, index + logicalDirection, false);
        return true;
    }

    private void reorder(int from, int to, boolean fromDrop) {
        if (sourceTabs == null || tabTypes == null) return;
        if (from < 0 || from >= tabTypes.length || tabTypes[from] == MainTabsManager.TabType.SEARCH) return;
        if (to >= tabTypes.length) {
            to = tabTypes.length - 1;
        }
        if (to < 0) to = 0;
        if (to < tabTypes.length && tabTypes[to] == MainTabsManager.TabType.SEARCH) {
            to = Math.max(0, to - 1);
        }
        if (from == to) return;
        final MainTabsManager.TabType fromType = tabTypes[from];
        final MainTabsManager.TabType toType = tabTypes[to];
        int srcFrom = -1, srcTo = -1;
        for (int i = 0; i < sourceTabs.size(); i++) {
            MainTabsManager.TabType t = sourceTabs.get(i).getType();
            if (srcFrom < 0 && t == fromType) srcFrom = i;
            if (srcTo < 0 && t == toType) srcTo = i;
        }
        if (srcFrom < 0 || srcTo < 0 || srcFrom == srcTo) return;
        if (!isEditorOwner()) return;
        if (fromDrop && drag != null && canAnimatePreview()) {
            drag.settlingToSlot = true;
            animateLift(drag, true);
        } else {
            invalidateActiveDrag();
        }
        MainTabsManager.Tab moved = sourceTabs.remove(srcFrom);
        sourceTabs.add(srcTo, moved);
        MainTabsManager.INSTANCE.saveTabsForAccount(boundCurrentAccount, sourceTabs);
        rebuildFromSource(canAnimatePreview());
        if (onReorderCommitted != null) {
            onReorderCommitted.run();
        }
    }
}
