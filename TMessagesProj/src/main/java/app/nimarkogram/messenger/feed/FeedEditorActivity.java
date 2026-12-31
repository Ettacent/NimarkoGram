// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Picture;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.BidiFormatter;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.core.widget.NestedScrollView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocalPeerSearch;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Components.RecyclerListView;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

import app.nimarkogram.messenger.AppConfig;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

final class FeedEditorActivity extends FeedFragment {
    private static final int SAVE = 1;
    private static final int DELETE = 2;
    private static final int SEARCH = 3;
    private static final int MORE = 4;
    private static final int CHOICE_MIN_HEIGHT_DP = 60;
    private static final Set<FeedEditorActivity> openEditors = Collections.newSetFromMap(new WeakHashMap<>());
    private FeedGroups.Group original;
    private final LinkedHashSet<Long> selected = new LinkedHashSet<>();
    private final Map<Long, FeedData.Subscription> cached = new HashMap<>();
    private EditText name;
    private TextView nameError;
    private FeedNameErrorReveal nameErrorReveal;
    private LimitCountView nameCount;
    private int nameErrorId;
    private ActionBarMenuItem searchItem;
    private TextWatcher searchWatcher;
    private LimitCountView count;
    private TextView empty;
    private RecyclerListView list;
    private StatusStrip statusStrip;
    private ChoiceAdapter adapter;
    private List<Choice> catalogChoices = Collections.emptyList();
    private View revealingResults;
    private int resultMotionGeneration;
    private Runnable removeSearchIcons;
    private String draftName;
    private String draftSearch = "";
    private ScrollAnchor browseAnchor;
    private ScrollAnchor pendingAnchor;
    private boolean restoringSearch;
    private boolean restoreNameFocus;
    private boolean closing;
    private EditorBackRegistration imeBack;
    private boolean catalogLoaded;
    private boolean loading;
    private boolean failed;

    FeedEditorActivity(int account, FeedGroups.Group original) {
        super(account);
        this.original = original;
        draftName = original == null ? "" : original.name;
        if (original != null) {
            selected.addAll(original.peers);
        }
    }

    @Override
    public boolean keepMaterialBackdropStationary() {
        return true;
    }

    static boolean hasDraftChannel(int account, long peer) {
        for (FeedEditorActivity editor : openEditors) {
            if (editor.currentAccount == account && editor.isOwner()
                    && (editor.selected.contains(peer) || editor.cached.containsKey(peer))) return true;
        }
        return false;
    }

    static void onChannelRemoved(int account, long peer) {
        for (FeedEditorActivity editor : openEditors) {
            if (editor.currentAccount == account && editor.isOwner()) {
                editor.selected.remove(peer);
                editor.reconcileSelection();
            }
        }
    }

    @Override
    public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) {
            return false;
        }
        openEditors.add(this);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
        getNotificationCenter().addObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().addObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().addObserver(this, NotificationCenter.channelRightsUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.feedChannelAccessChanged);
        return true;
    }

    @Override
    public void clearViews() {
        if (fragmentView != null) {
            restoreNameFocus = name != null && name.hasFocus();
        }
        super.clearViews();
    }

    @Override
    public View createView(Context context) {
        ScrollAnchor previousAnchor = catalogAnchor();
        ScrollAnchor previousBrowseAnchor = browseAnchor;
        boolean reopenSearch = searchOpen();
        boolean nameHadFocus = name != null && (restoreNameFocus || name.hasFocus());
        int selectionStart = nameHadFocus ? name.getSelectionStart() : -1;
        int selectionEnd = nameHadFocus ? name.getSelectionEnd() : -1;
        restoreNameFocus = false;
        String previousQuery = draftSearch;
        actionBar.closeSearchField();
        unwatchSearch();
        finishSearchMotion();
        unregisterImeBack();
        draftSearch = "";
        browseAnchor = previousBrowseAnchor;

        setupActionBar(original == null ? R.string.NM_Feed_NewCategory : R.string.NM_Feed_EditCategory);
        actionBar.setAdditionalTextLeft(-dp(14));
        actionBar.setTitleRightMargin(-dp(14));
        ActionBarMenu menu = actionBar.createMenu();
        menu.clearItems();
        menu.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        boolean rtl = LocaleController.isRTL;
        ActionBarMenuItem search = menu.addItem(SEARCH, R.drawable.msg_search).setIsSearchField(true, rtl);
        searchItem = search;
        search.setContentDescription(getString(R.string.NM_Feed_SearchChannels));
        search.setSearchFieldHint(getString(R.string.Search));
        if (original != null) {
            ActionBarMenuItem more = menu.addItem(MORE, R.drawable.ic_ab_other);
            more.setContentDescription(getString(R.string.AccDescrMoreOptions));
            more.addSubItem(DELETE, R.drawable.msg_delete, getString(R.string.NM_Feed_DeleteCategory));
        }
        ActionBarMenuItem save = menu.addItem(SAVE, R.drawable.ic_ab_done);
        save.setContentDescription(getString(R.string.Save));
        search.setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onPreToggleSearch() {
                if (!canToggleSearch()) {
                    return;
                }
                finishSearchIcons();
                if (!search.isSearchFieldVisible2()) {
                    search.getSearchField().setFocusableInTouchMode(true);
                    search.getSearchClearButton().setEnabled(true);
                    search.getSearchContainer().setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
                    if (!restoringSearch && canInteract() && menu.isShown() && menu.isAttachedToWindow() && ContentPageMotion.enabled()) {
                        fadeSearchIcons(menu, search);
                    }
                }
            }

            @Override
            public boolean shouldAnimateMenuItem(ActionBarMenuItem item) {
                return item != save;
            }

            @Override
            public boolean canToggleSearch() {
                return search == searchItem && (searchOpen() || restoringSearch || canInteract() && !closing);
            }

            @Override
            public void onSearchExpand() {
                if (search != searchItem || !search.isSearchFieldVisible2()) {
                    return;
                }
                setMoreVisible(menu, false);
                EditText field = search.getSearchField();
                if (searchWatcher == null) {
                    searchWatcher = watcher(() -> {
                        if (search == searchItem && searchOpen() && !restoringSearch && !closing && isOwner()) {
                            updateSearch(field.getText().toString());
                        }
                    });
                    field.addTextChangedListener(searchWatcher);
                }
                field.setOnTouchListener((v, event) -> closing || search != searchItem || !searchOpen());
                field.setTextSize(16);
                field.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
                if (rtl) {
                    field.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                    field.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
                    ((HorizontalScrollView) search.getSearchContainer().getParent()).setFillViewport(true);
                }
                updateImeBackRegistration();
            }

            @Override
            public void onSearchCollapse() {
                if (search != searchItem || search.isSearchFieldVisible2()) {
                    return;
                }
                unwatchSearch();
                search.getSearchField().setFocusable(false);
                search.getSearchClearButton().setEnabled(false);
                search.getSearchContainer().setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                updateImeBackRegistration();
                if (!closing) {
                    setMoreVisible(menu, true);
                    updateSearch("");
                }
            }
        });

        releaseInAppNotificationPanel();
        FrameLayout host = new FrameLayout(context);
        host.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        NestedScrollView root = new NestedScrollView(context);
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        root.setFillViewport(true);
        root.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        root.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
        root.setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        fragmentView = host;
        root.setFocusableInTouchMode(true);
        LinearLayout body = newColumn(context);
        body.setPaddingRelative(dp(12), dp(12), dp(12), 0);
        root.addView(body, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        EditText nameField = createNameField(context);
        name = nameField;
        LinearLayout nameSection = newColumn(context);
        nameSection.setBackground(Theme.createRoundRectDrawable(dp(16), getThemedColor(Theme.key_windowBackgroundWhite)));
        body.addView(nameSection, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        LinearLayout nameRow = new LinearLayout(context);
        nameRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameSection.addView(nameRow, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nameCount = new LimitCountView(context, getThemedColor(Theme.key_windowBackgroundWhiteGrayText2),
                13, FeedGroups.MAX_NAME_LENGTH, R.string.NM_Feed_NameCount);
        nameCount.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        nameCount.setPadding(rtl ? dp(16) : 0, 0, rtl ? 0 : dp(16), 0);
        if (rtl) nameRow.addView(nameCount);
        nameRow.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (!rtl) nameRow.addView(nameCount);
        updateNameCount();
        nameError = label(context, 13, Theme.key_text_RedRegular);
        nameError.setPaddingRelative(dp(16), 0, dp(16), dp(10));
        nameError.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        nameError.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        nameErrorReveal = new FeedNameErrorReveal(context, nameError);
        nameSection.addView(nameErrorReveal, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        renderNameError(false);
        nameErrorReveal.addOnLayoutChangeListener((caption, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (caption == nameErrorReveal) {
                revealFocusedNameError();
            }
        });

        LinearLayout group = newColumn(context);
        group.setBackground(Theme.createRoundRectDrawable(dp(16), getThemedColor(Theme.key_windowBackgroundWhite)));
        group.setClipToOutline(true);
        LinearLayout.LayoutParams groupParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        groupParams.topMargin = dp(12);
        body.addView(group, groupParams);

        LinearLayout heading = new LinearLayout(context);
        heading.setMinimumHeight(dp(40));
        heading.setGravity(Gravity.CENTER_VERTICAL);
        heading.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        TextView channelLabel = label(context, 14, Theme.key_windowBackgroundWhiteBlueHeader);
        channelLabel.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        channelLabel.setText(getString(R.string.NM_SettingsChannels));
        channelLabel.setTypeface(AndroidUtilities.bold());
        androidx.core.view.ViewCompat.setAccessibilityHeading(channelLabel, true);
        heading.addView(channelLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        count = new LimitCountView(context, getThemedColor(Theme.key_windowBackgroundWhiteGrayText2),
                14, FeedGroups.MAX_SOURCES, R.string.NM_Feed_SelectedCount);
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout.LayoutParams countParams = new LinearLayout.LayoutParams(-2,-2);
        countParams.setMarginStart(dp(8));
        heading.addView(count, countParams);
        group.addView(heading, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        list = newList(context);
        RecyclerListView catalog = list;
        catalog.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (catalog == list) {
                pendingAnchor = null;
            }
        });
        adapter = new ChoiceAdapter(catalog);
        list.setAdapter(adapter);
        int catalogMinHeight = dp(2 * CHOICE_MIN_HEIGHT_DP);
        group.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, catalogMinHeight, 1));
        empty = addEmptyLabel(group, catalogMinHeight);
        statusStrip = new StatusStrip(context, true);
        statusStrip.addState(R.string.NM_Feed_LoadingChannels, 0, null);
        statusStrip.addState(R.string.NM_Feed_ChannelLoadError, R.string.Retry, this::loadCatalog);
        body.addView(statusStrip, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        name.addTextChangedListener(watcher(() -> {
            if (name == nameField && isOwner()) {
                String previous = draftName;
                draftName = nameField.getText().toString();
                if (nameErrorId != 0 && !previous.equals(draftName)) setNameError(0);
                updateNameCount();
                renderNameError(true);
            }
        }));
        name.setOnFocusChangeListener((v, focused) -> {
            if (v == name) {
                updateImeBackRegistration();
            }
        });
        host.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View view) {
                if (view == fragmentView) {
                    updateImeBackRegistration();
                }
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                if (view == fragmentView) {
                    finishSearchMotion();
                    unregisterImeBack();
                }
            }
        });
        boolean restoreSearch = reopenSearch && isOwner();
        if (restoreSearch) {
            draftSearch = previousQuery;
            restoringSearch = true;
            try {
                menu.openSearchField(true, false, previousQuery, false);
            } finally {
                restoringSearch = false;
            }
        }
        if (nameHadFocus && isOwner()) {
            if (name.requestFocus() && selectionStart >= 0 && selectionEnd >= 0) {
                name.setSelection(Math.min(selectionStart, name.length()), Math.min(selectionEnd, name.length()));
            }
        } else if (!restoreSearch) {
            root.requestFocus();
        }
        pendingAnchor = previousAnchor;
        rebuildChoices();
        return host;
    }

    private void fadeSearchIcons(ActionBarMenu menu, ActionBarMenuItem search) {
        ViewGroup bar = (ViewGroup) menu.getParent();
        if (bar.getWidth() == 0 || bar.getHeight() == 0) {
            return;
        }
        Picture glyphs = new Picture();
        Canvas canvas = glyphs.beginRecording(bar.getWidth(), bar.getHeight());
        int[] origin = new int[2], position = new int[2];
        bar.getLocationInWindow(origin);
        for (int i = 0; i < menu.getChildCount(); i++) {
            View child = menu.getChildAt(i);
            if (child instanceof ActionBarMenuItem item && (item == search || item.hasSubMenu()) && item.isShown()) {
                View icon = item.getIconView();
                icon.getLocationInWindow(position);
                canvas.save();
                canvas.translate(position[0] - origin[0], position[1] - origin[1]);
                icon.draw(canvas);
                canvas.restore();
            }
        }
        glyphs.endRecording();
        View paint = new View(bar.getContext()) {
            @Override protected void onDraw(Canvas c) {
                c.drawPicture(glyphs);
            }
        };
        paint.layout(0, 0, bar.getWidth(), bar.getHeight());
        bar.getOverlay().add(paint);
        class IconFade implements android.view.ViewTreeObserver.OnPreDrawListener, Runnable {
            @Override public boolean onPreDraw() {
                if (removeSearchIcons == this) {
                    float alpha = search.getIconView().getAlpha();
                    paint.setAlpha(alpha);
                    if (alpha == 0f || !searchOpen()) {
                        finishSearchIcons();
                    }
                }
                return true;
            }

            @Override public void run() {
                if (bar.getViewTreeObserver().isAlive()) {
                    bar.getViewTreeObserver().removeOnPreDrawListener(this);
                }
                bar.getOverlay().remove(paint);
            }
        }
        IconFade fade = new IconFade();
        removeSearchIcons = fade;
        bar.getViewTreeObserver().addOnPreDrawListener(fade);
    }

    private void finishSearchIcons() {
        if (removeSearchIcons != null) {
            removeSearchIcons.run();
            removeSearchIcons = null;
        }
    }

    private void finishResultMotion() {
        if (revealingResults != null) {
            resultMotionGeneration++;
            revealingResults.animate().cancel();
            revealingResults.setAlpha(1f);
            revealingResults = null;
        }
    }

    private void finishSearchMotion() {
        finishSearchIcons();
        finishResultMotion();
    }

    private void setMoreVisible(ActionBarMenu menu, boolean visible) {
        if (original != null) {
            menu.getItem(MORE).setVisibility(visible ? View.VISIBLE : View.GONE);
        }
    }

    private void updateImeBackRegistration() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (!closing && fragmentView != null && canInteract()
                && (searchOpen() || name != null && name.hasFocus())) {
            if (imeBack == null) {
                imeBack = EditorBackRegistration.register(fragmentView, this::onToolbarBack);
            }
        } else {
            unregisterImeBack();
        }
    }

    private void unregisterImeBack() {
        if (imeBack != null) {
            imeBack.unregister();
            imeBack = null;
        }
    }

    @android.annotation.TargetApi(33)
    private static final class EditorBackRegistration {
        private final OnBackInvokedDispatcher dispatcher;
        private final OnBackInvokedCallback callback;
        private boolean registered = true;

        private EditorBackRegistration(OnBackInvokedDispatcher dispatcher, Runnable back) {
            this.dispatcher = dispatcher;
            callback = () -> {
                if (registered) {
                    back.run();
                }
            };
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback);
        }

        static EditorBackRegistration register(View view, Runnable back) {
            OnBackInvokedDispatcher dispatcher = view.findOnBackInvokedDispatcher();
            return dispatcher == null ? null : new EditorBackRegistration(dispatcher, back);
        }

        void unregister() {
            registered = false;
            dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }

    private boolean searchOpen() {
        return searchItem != null && searchItem.isSearchFieldVisible2();
    }

    private void unwatchSearch() {
        if (searchWatcher != null) {
            searchItem.getSearchField().removeTextChangedListener(searchWatcher);
            searchWatcher = null;
        }
    }

    private void closeSearch() {
        if (searchOpen()) {
            actionBar.closeSearchField();
        }
    }

    private ScrollAnchor catalogAnchor() {
        if (pendingAnchor != null || adapter == null) {
            return pendingAnchor;
        }
        return ScrollAnchor.capture(list, choiceKeys(adapter.rows));
    }

    private void updateSearch(String query) {
        if (draftSearch.equals(query)) {
            return;
        }
        boolean wasSearching = !draftSearch.trim().isEmpty();
        draftSearch = query;
        boolean filtered = !draftSearch.trim().isEmpty();
        if (!wasSearching && filtered) {
            browseAnchor = catalogAnchor();
        }
        if (filtered) {
            pendingAnchor = null;
        } else if (wasSearching) {
            pendingAnchor = browseAnchor;
            browseAnchor = null;
        }
        showChoices(true);
    }

    private EditText createNameField(Context context) {
        EditText field = new EditText(context) {
            @Override
            public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(info);
                if (this == name && nameCount != null) {
                    androidx.core.view.accessibility.AccessibilityNodeInfoCompat.wrap(info)
                            .setStateDescription(nameCount.getContentDescription());
                }
                if (this == name && nameErrorId != 0) {
                    info.setContentInvalid(true);
                    info.setError(nameMessage(nameErrorId));
                }
            }
        };
        field.setHint(getString(R.string.NM_Feed_Name));
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setOnEditorActionListener((v, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) {
                return false;
            }
            AndroidUtilities.hideKeyboard(v);
            v.clearFocus();
            return true;
        });
        field.setText(draftName);
        field.setFilters(new InputFilter[]{new FeedCategoryName(original == null ? null : original.name, message -> {
            if (field == name && isOwner()) field.announceForAccessibility(nameMessage(message));
        })});
        field.setTextSize(17);
        field.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        field.setHintTextColor(getThemedColor(Theme.key_windowBackgroundWhiteHintText));
        field.setBackground(null);
        field.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        field.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        field.setMinHeight(dp(52));
        field.setPaddingRelative(dp(16), dp(8), dp(16), dp(8));
        return field;
    }

    private String editedName() {
        return original != null && original.name.equals(draftName) ? original.name : FeedCategoryName.trimmed(draftName);
    }

    private String nameMessage(int id) {
        if (id == R.string.NM_Feed_NameTooLong || id == R.string.NM_Feed_NameLegacy) {
            return LocaleController.formatString(id, FeedGroups.MAX_NAME_LENGTH);
        }
        return getString(id);
    }

    private void updateNameCount() {
        int current = FeedCategoryName.length(draftName);
        int max = FeedGroups.MAX_NAME_LENGTH;
        nameCount.setCount(current, LocaleController.getInstance().getCurrentLocale());
        boolean over = current > max && (original == null || !original.name.equals(draftName));
        nameCount.setTextColor(getThemedColor(over ? Theme.key_text_RedRegular : Theme.key_windowBackgroundWhiteGrayText2));
    }

    private void setNameError(int message) {
        if (nameErrorId != message) {
            nameErrorId = message;
            renderNameError(true);
            name.sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED);
        }
    }

    private void focusNameError(int message) {
        closeSearch();
        setNameError(message);
        name.requestFocus();
        revealFocusedNameError();
    }

    private void revealFocusedNameError() {
        if (nameErrorId != 0 && name.isFocused() && nameErrorReveal.isFullyRevealed()
                && nameErrorReveal.getHeight() > 0) {
            View section = (View) nameErrorReveal.getParent();
            section.requestRectangleOnScreen(new Rect(0, 0, section.getWidth(), nameErrorReveal.getBottom()),
                    !ContentPageMotion.enabled());
        }
    }

    private void renderNameError(boolean animate) {
        int caption = nameErrorId;
        if (caption == 0 && original != null && FeedCategoryName.length(draftName) > FeedGroups.MAX_NAME_LENGTH) {
            caption = original.name.equals(draftName) ? R.string.NM_Feed_NameLegacy : R.string.NM_Feed_NameTooLong;
        }
        nameErrorReveal.setCaption(caption == 0 ? null : nameMessage(caption),
                getThemedColor(caption == R.string.NM_Feed_NameLegacy
                        ? Theme.key_windowBackgroundWhiteGrayText2 : Theme.key_text_RedRegular), animate);
    }

    private static TextWatcher watcher(Runnable runnable) {
        return new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                runnable.run();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        };
    }

    @Override
    public void onResume() {
        super.onResume();
        if (canInteract()) {
            rebuildChoices();
            updateImeBackRegistration();
            loadCatalog();
        }
    }

    @Override
    public void onPause() {
        finishSearchMotion();
        super.onPause();
        unregisterImeBack();
        loading = false;
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().removeObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().removeObserver(this, NotificationCenter.channelRightsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.feedChannelAccessChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
        super.onFragmentDestroy();
        onSessionEnded();
    }

    @Override
    void onSessionEnded() {
        openEditors.remove(this);
        finishSearchMotion();
        catalogChoices = Collections.emptyList();
        unregisterImeBack();
        cached.clear();
        selected.clear();
        browseAnchor = null;
        pendingAnchor = null;
        unwatchSearch();
        if (searchItem != null && searchItem.isSearchFieldVisible()) {
            searchItem.setSearchFieldText("", false);
            AndroidUtilities.hideKeyboard(searchItem.getSearchField());
        }
        searchItem = null;
        draftName = "";
        if (adapter != null) {
            adapter.clear();
            setNameError(0);
            name.setText(null);
            updateNameCount();
            renderNameError(false);
        }
        draftSearch = "";
    }

    @Override
    public void didReceivedNotification(int event, int account, Object... args) {
        super.didReceivedNotification(event, account, args);
        if (event == NotificationCenter.nimarkoChatProtectionChanged) {
            if (args.length > 0 && args[0] instanceof Integer changed
                    && (changed < 0 || changed == currentAccount) && isOwner()) rebuildChoices();
            return;
        }
        if (account != currentAccount || !isOwner()) {
            return;
        }
        boolean avatarChanged = args.length > 0 && args[0] instanceof Integer
                && ((Integer) args[0] & MessagesController.UPDATE_MASK_CHAT_AVATAR) != 0;
        if (event == NotificationCenter.feedChannelAccessChanged || event == NotificationCenter.dialogsNeedReload || event == NotificationCenter.channelRightsUpdated
                || event == NotificationCenter.updateInterfaces && (FeedData.mayAffectChannels(args) || avatarChanged)) {
            rebuildChoices();
        }
    }

    private void loadCatalog() {
        if (loading) {
            return;
        }
        loading = true;
        failed = false;
        long ticket = lifetime.ticket();
        if (!FeedData.loadCatalog(getMessagesStorage(), null, (chats, error) -> {
            if (accepts(ticket)) {
                loading = false;
                catalogLoaded = true;
                failed = error;
                if (!error) {
                    cached.clear();
                }
                cached.putAll(chats);
                rebuildChoices();
            }
        })) {
            loading = false;
            catalogLoaded = true;
            failed = true;
        }
        rebuildChoices();
    }

    private TLGen_Chat eligibleChat(long peer) {
        FeedData.Subscription subscription = cached.get(peer);
        if (subscription == null) {
            return null;
        }
        TLGen_Chat chat = getMessagesController().getChat(peer);
        if (chat == null || chat.min) {
            chat = subscription.chat;
        }
        TLGen_Dialog dialog = getMessagesController().getDialog(-peer);
        boolean archived = dialog != null ? dialog.folder_id == 1 : subscription.archived;
        return FeedData.eligible(getMessagesController(), currentAccount, chat, archived) ? chat : null;
    }

    private void reconcileSelection() {
        if (original != null) {
            FeedGroups.Group current = FeedStore.load(getUserConfig()).find(original.id);
            if (current != null && current.name.equals(original.name) && current.peers.size() < original.peers.size()
                    && original.peers.containsAll(current.peers)) {
                for (long peer : original.peers) {
                    if (!current.peers.contains(peer)) selected.remove(peer);
                }
                original = current;
            }
        }
    }

    private void rebuildChoices() {
        if (adapter == null || !isOwner()) {
            return;
        }
        reconcileSelection();
        FeedData.mergeLiveDialogs(cached, getMessagesController(), null);
        List<Choice> next = new ArrayList<>();
        for (long peer : cached.keySet()) {
            TLGen_Chat chat = eligibleChat(peer);
            if (chat != null && chat.title != null) {
                next.add(new Choice(peer, chat.title, chat));
            }
        }
        Collator collator = Collator.getInstance(LocaleController.getInstance().getCurrentLocale());
        next.sort((first, second) -> {
            int titleOrder = collator.compare(first.title, second.title);
            return titleOrder == 0 ? Long.compare(first.peer, second.peer) : titleOrder;
        });
        for (long peer : selected) {
            if ((cached.containsKey(peer) || !loading || catalogLoaded || NativeFeedSources.knownUnavailable(currentAccount, peer))
                    && eligibleChat(peer) == null) {
                next.add(unavailableChoice(peer));
            }
        }
        catalogChoices = next;
        updateCount();
        showChoices(false);
    }

    private static boolean matchesUsername(TLGen_Chat chat, String prefix) {
        if (prefix.isEmpty()) return false;
        if (chat.username != null && chat.username.regionMatches(true, 0, prefix, 0, prefix.length())) return true;
        if (chat.usernames != null) {
            for (TLGen_Username item : chat.usernames) {
                if (item != null && item.active && item.username != null
                        && item.username.regionMatches(true, 0, prefix, 0, prefix.length())) return true;
            }
        }
        return false;
    }

    private void showChoices(boolean queryChanged) {
        if (adapter == null || !isOwner()) {
            return;
        }
        String query = android.icu.lang.UCharacter.foldCase(draftSearch.trim(), true);
        List<Choice> next = catalogChoices;
        if (!query.isEmpty()) {
            boolean byHandle = query.startsWith("@");
            String prefix = byHandle ? query.substring(1) : query;
            LocalPeerSearch search = new LocalPeerSearch(draftSearch);
            next = new ArrayList<>();
            for (Choice choice : catalogChoices) {
                if (choice.chat == null) continue;
                if (choice.searchTitle.contains(query)
                        || search.match(choice.title, null, choice.chat.username) != null
                        || matchesUsername(choice.chat, prefix)) {
                    next.add(choice);
                }
            }
        }
        if (queryChanged) {
            for (Choice choice : next) {
                TLGen_Chat live = eligibleChat(choice.peer);
                if (live != choice.chat || live != null && !TextUtils.equals(live.title, choice.title)) {
                    rebuildChoices();
                    return;
                }
            }
        }
        boolean rowsChanged = !adapter.rows.equals(next);
        if (rowsChanged) {
            if (queryChanged) {
                long now = android.os.SystemClock.uptimeMillis();
                MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
                list.dispatchTouchEvent(cancel);
                cancel.recycle();
                list.cancelPendingInputEvents();
            }
            adapter.submit(next);
        }
        if (pendingAnchor != null) {
            pendingAnchor.restore(list, choiceKeys(next));
        }
        CharSequence oldMessage = empty.getText();
        renderStatus(query.isEmpty());
        View result = next.isEmpty() ? empty : list;
        boolean animate = queryChanged && !closing && canInteract()
                && result.isAttachedToWindow() && ContentPageMotion.enabled();
        if (revealingResults != null && (revealingResults != result || queryChanged && !animate)) {
            finishResultMotion();
        }
        if (animate && revealingResults == null && (rowsChanged || !TextUtils.equals(oldMessage, empty.getText()))) {
            revealingResults = result;
            result.setAlpha(.55f);
            int generation = ++resultMotionGeneration;
            result.animate().alpha(1f).setDuration(150).withEndAction(() -> {
                if (resultMotionGeneration == generation) {
                    revealingResults = null;
                }
            }).start();
        }
    }

    private void renderStatus(boolean unfiltered) {
        int state = loading ? R.string.NM_Feed_LoadingChannels : failed ? R.string.NM_Feed_ChannelLoadError : 0;
        int emptyMessage = 0;
        if (adapter.rows.isEmpty()) {
            emptyMessage = state != 0 ? state : unfiltered ? R.string.NM_Feed_NoChannels : R.string.NoResult;
        }
        list.setVisibility(emptyMessage == 0 ? View.VISIBLE : View.GONE);
        statusStrip.show(state, emptyMessage, empty);
        statusStrip.setVisibility(state == 0 || loading && emptyMessage != 0 ? View.GONE : View.VISIBLE);
    }

    private void updateCount() {
        count.setCount(selected.size(), LocaleController.getInstance().getCurrentLocale());
    }

    private static final class LimitCountView extends TextView {
        private final int limit, description;
        private String[] numbers;
        private float[] widths;
        private final ValueAnimator roll = new ValueAnimator();
        private Locale locale;
        private String suffix;
        private float suffixWidth;
        private int target = -1;
        private float position;

        LimitCountView(Context context, int color, int sizeSp, int limit, int description) {
            super(context);
            this.limit = limit;
            this.description = description;
            setTextSize(sizeSp);
            setTextColor(color);
            setFontFeatureSettings("tnum");
            setTextDirection(View.TEXT_DIRECTION_LTR);
            setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            setMaxLines(1);
            roll.setDuration(180);
            roll.setInterpolator(new DecelerateInterpolator());
            roll.addUpdateListener(animation -> {
                position = (float) animation.getAnimatedValue();
                invalidate();
            });
        }

        void setCount(int value, Locale currentLocale) {
            boolean reformat = !currentLocale.equals(locale) || numbers == null || value >= numbers.length;
            if (reformat) {
                int capacity = Math.max(limit, value) + 1;
                numbers = new String[capacity];
                widths = new float[capacity];
                locale = currentLocale;
                setTextLocale(locale);
                float widest = 0;
                for (int i = 0; i < numbers.length; i++) {
                    numbers[i] = String.format(locale, "%d", i);
                    widths[i] = getPaint().measureText(numbers[i]);
                    widest = Math.max(widest, widths[i]);
                }
                suffix = "/" + numbers[limit];
                suffixWidth = getPaint().measureText(suffix);
                setWidth(getCompoundPaddingLeft() + (int) Math.ceil(widest + suffixWidth) + getCompoundPaddingRight());
            }
            if (!reformat && target == value) {
                return;
            }
            roll.cancel();
            target = value;
            setText(numbers[value] + suffix);
            setContentDescription(LocaleController.formatString(description, value, limit));
            if (!reformat && isLaidOut() && isShown() && ContentPageMotion.enabled() && position != value) {
                roll.setFloatValues(position, value);
                roll.setCurrentFraction(0f);
                roll.start();
            } else {
                position = value;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (target < 0) return;
            Paint paint = getPaint();
            paint.setColor(getCurrentTextColor());
            float split = getWidth() - getCompoundPaddingRight() - suffixWidth;
            int baseline = getBaseline();
            canvas.drawText(suffix, split, baseline, paint);
            int lower = (int) position;
            float fraction = position - lower;
            int alpha = paint.getAlpha();
            float travel = paint.getTextSize() * .55f;
            paint.setAlpha(Math.round(alpha * (1f - fraction)));
            canvas.drawText(numbers[lower], split - widths[lower], baseline - travel * fraction, paint);
            if (fraction > 0) {
                paint.setAlpha(Math.round(alpha * fraction));
                canvas.drawText(numbers[lower + 1], split - widths[lower + 1], baseline + travel * (1f - fraction), paint);
            }
            paint.setAlpha(alpha);
        }

        @Override
        protected void onDetachedFromWindow() {
            roll.cancel();
            position = target;
            super.onDetachedFromWindow();
        }
    }

    private void toggle(Choice choice, ChoiceRow row) {
        if (closing || !canInteract()) {
            return;
        }
        if (selected.remove(choice.peer)) {
            if (choice.chat == null || eligibleChat(choice.peer) == null) {
                rebuildChoices();
                return;
            }
        } else {
            if (choice.chat == null || eligibleChat(choice.peer) == null) {
                rebuildChoices();
                showMessage(R.string.NM_Feed_UnavailableChannel);
                return;
            }
            if (selected.size() >= FeedGroups.MAX_SOURCES) {
                showMessage(R.string.NM_Feed_TooManyChannels);
                return;
            }
            selected.add(choice.peer);
        }
        row.setChecked(selected.contains(choice.peer), row.isShown() && ContentPageMotion.enabled());
        updateCount();
    }

    private boolean hasChanges() {
        String title = editedName();
        if (original == null) {
            return !title.isEmpty() || !selected.isEmpty();
        }
        return !title.equals(original.name) || !sameSources();
    }

    private boolean sameSources() {
        return original != null && selected.size() == original.peers.size() && selected.containsAll(original.peers);
    }

    @Override
    void onToolbarBack() {
        if (canInteract() && onBackPressed(true)) {
            closeEditor();
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (closing || !super.onBackPressed(invoked)) {
            return false;
        }
        if (searchOpen()) {
            if (invoked) {
                closeSearch();
            }
            return false;
        }
        if (canInteract() && hasChanges()) {
            if (invoked) {
                showDraftDialog();
            }
            return false;
        }
        return true;
    }

    @Override
    public boolean canBeginSlide() {
        return onBackPressed(true);
    }

    private void showDraftDialog() {
        if (getParentActivity() == null || getVisibleDialog() != null && getVisibleDialog().isShowing()) {
            return;
        }
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                .setTitle(getString(R.string.NM_SettingsDiscardCategory))
                .setCompactButtons()
                .setPositiveButton(getString(R.string.Save), (dialog, which) -> {
                    dialog.dismiss();
                    save();
                })
                .setNegativeButton(getString(R.string.Cancel), null)
                .setNeutralButton(getString(R.string.Discard), (dialog, which) -> {
                    if (canInteract()) {
                        closeEditor();
                    }
                }).create());
    }

    @Override
    void onAction(int id) {
        if (closing) {
            return;
        }
        if (id == SAVE) {
            save();
        } else if (id == DELETE && original != null) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setTitle(getString(R.string.NM_Feed_DeleteCategory))
                    .setMessage(LocaleController.formatString(R.string.NM_Feed_ConfirmDelete,
                            BidiFormatter.getInstance(LocaleController.isRTL).unicodeWrap(original.name)))
                    .setNegativeButton(getString(R.string.Cancel), null)
                    .setPositiveButton(getString(R.string.Delete), (dialog, which) -> delete()).create());
        }
    }

    private void save() {
        if (closing || !canInteract()) {
            return;
        }
        String title = editedName();
        if (title.isEmpty()) {
            focusNameError(R.string.NM_Feed_NameRequired);
            return;
        }
        boolean renamed = original == null || !title.equals(original.name);
        if (renamed && FeedCategoryName.length(title) > FeedGroups.MAX_NAME_LENGTH) {
            focusNameError(R.string.NM_Feed_NameTooLong);
            return;
        }
        reconcileSelection();
        if (original == null && selected.isEmpty()) {
            showMessage(R.string.NM_Feed_ChannelsRequired);
            return;
        }
        for (long peer : selected) {
            if ((original == null || !original.peers.contains(peer)) && eligibleChat(peer) == null) {
                closeSearch();
                rebuildChoices();
                showMessage(R.string.NM_Feed_RemoveUnavailable);
                return;
            }
        }
        FeedGroups latest = FeedStore.load(getUserConfig());
        String id = original == null ? UUID.randomUUID().toString() : original.id;
        if (renamed && !latest.canName(id, title)) {
            focusNameError(R.string.NM_Feed_DuplicateName);
            return;
        }
        try {
            FeedGroups.Group updated = new FeedGroups.Group(id, title, sameSources() ? original.peers : selected);
            FeedGroups next = latest.save(original, updated);
            boolean unchangedSelected = updated.equals(original) && id.equals(latest.selected);
            if (unchangedSelected ? canInteract() : FeedStore.save(getUserConfig(), lifetime, next)) {
                closeEditor();
                return;
            }
        } catch (IllegalArgumentException ignored) {
        }
        showMessage(R.string.NM_Feed_SaveError);
    }

    private void delete() {
        if (!closing && canInteract()) {
            try {
                FeedGroups latest = FeedStore.load(getUserConfig());
                if (FeedStore.save(getUserConfig(), lifetime, latest.delete(original))) {
                    closeEditor();
                    return;
                }
            } catch (IllegalArgumentException ignored) {
            }
            showMessage(R.string.NM_Feed_SaveError);
        }
    }

    private void closeEditor() {
        closing = true;
        unwatchSearch();
        unregisterImeBack();
        AndroidUtilities.hideKeyboard(searchOpen() ? searchItem.getSearchField() : name);
        finishFragment();
    }

    private static final class Choice {
        final long peer;
        final String title;
        final String searchTitle;
        final TLGen_Chat chat;
        final long photoId;

        Choice(long peer, String title, TLGen_Chat chat) {
            this.peer = peer;
            this.title = title;
            searchTitle = android.icu.lang.UCharacter.foldCase(title, true);
            this.chat = chat;
            photoId = chat == null || chat.photo == null ? 0 : chat.photo.photo_id;
        }

        boolean sameContent(Choice other) {
            return (chat == null) == (other.chat == null) && photoId == other.photoId
                    && title.equals(other.title);
        }
    }

    private static Choice unavailableChoice(long peer) {
        return new Choice(peer, getString(R.string.NM_Feed_UnavailableChannel), null);
    }

    private static List<Long> choiceKeys(List<Choice> choices) {
        List<Long> keys = new ArrayList<>(choices.size());
        for (Choice choice : choices) {
            keys.add(choice.peer);
        }
        return keys;
    }

    private final class ChoiceAdapter extends RecyclerListView.SelectionAdapter {
        private final RecyclerListView catalog;
        private List<Choice> rows = Collections.emptyList();

        ChoiceAdapter(RecyclerListView catalog) {
            this.catalog = catalog;
            setHasStableIds(true);
        }

        void clear() {
            boolean hadRows = !rows.isEmpty();
            rows = Collections.emptyList();
            for (int i = 0; i < catalog.getChildCount(); i++) {
                ((ChoiceRow) catalog.getChildAt(i)).clear();
            }
            if (hadRows) {
                notifyDataSetChanged();
            }
        }

        void submit(List<Choice> next) {
            Choice oldLast = rows.isEmpty() ? null : rows.get(rows.size() - 1);
            Choice newLast = next.isEmpty() ? null : next.get(next.size() - 1);
            DiffUtil.DiffResult diff = diffRows(rows, next, (a, b) -> a.peer == b.peer,
                    (a, b) -> a.sameContent(b) && (a == oldLast) == (b == newLast));
            List<Long> keys = choiceKeys(next);
            ScrollAnchor anchor = ScrollAnchor.capture(catalog, keys);
            for (int i = 0; i < catalog.getChildCount(); i++) {
                ChoiceRow row = (ChoiceRow) catalog.getChildAt(i);
                int position = keys.indexOf(row.getTag());
                if (position < 0) {
                    row.clear();
                } else {
                    row.bind(next.get(position), position + 1 < next.size());
                }
            }
            boolean restore = anchor != null
                    && (!anchor.key.equals(catalog.getChildAt(0).getTag())
                        || choiceKeys(rows).indexOf(anchor.key) != keys.indexOf(anchor.key));
            rows = next;
            diff.dispatchUpdatesTo(this);
            if (restore) {
                anchor.restore(catalog, keys);
            }
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public long getItemId(int position) {
            return rows.get(position).peer;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.itemView.getTag() != null;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            ChoiceRow row = new ChoiceRow(parent.getContext());
            row.setLayoutParams(new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            RecyclerView.ViewHolder holder = new RecyclerView.ViewHolder(row) {};
            row.setOnClickListener(v -> {
                int position = holder.getAdapterPosition();
                if (adapter != this || !canInteract() || position < 0 || position >= rows.size()) {
                    return;
                }
                Choice choice = rows.get(position);
                if (Long.valueOf(choice.peer).equals(row.getTag())) {
                    toggle(choice, row);
                }
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ChoiceRow row = (ChoiceRow) holder.itemView;
            Choice choice = rows.get(position);
            if (!isOwner()) {
                row.clear();
            } else if (choice.chat != null && eligibleChat(choice.peer) == null) {
                if (selected.contains(choice.peer)) {
                    row.bind(unavailableChoice(choice.peer), position + 1 < rows.size());
                } else {
                    row.clear();
                }
            } else {
                row.bind(choice, position + 1 < rows.size());
            }
        }

        @Override
        public void onViewRecycled(RecyclerView.ViewHolder holder) {
            ((ChoiceRow) holder.itemView).clear();
            super.onViewRecycled(holder);
        }
    }

    private final class ChoiceRow extends CheckBoxCell {
        private Choice bound;

        ChoiceRow(Context context) {
            super(context, CheckBoxCell.TYPE_CHECK_BOX_USER, 21, true, getResourceProvider());
            getCheckBoxRound().setColor(Theme.key_switch2TrackChecked, Theme.key_radioBackground, Theme.key_checkboxCheck);
            setBackgroundColor(getThemedColor(Theme.key_windowBackgroundWhite));
            app.nimarkogram.messenger.utils.ui.RowPressFeedback.apply(this, getResourceProvider(), 12);
        }

        @Override
        public void setNeedDivider(boolean divider) {
            super.setNeedDivider(divider);
            setWillNotDraw(!divider);
        }

        void bind(Choice choice, boolean divider) {
            setNeedDivider(divider);
            boolean checked = selected.contains(choice.peer);
            if (bound == null || bound.peer != choice.peer) snapCheck(checked);
            else setChecked(checked, false);
            if (bound != null && bound.peer == choice.peer && bound.sameContent(choice)) {
                bound = choice;
                return;
            }
            bound = choice;
            setTag(choice.peer);
            bindUserOrChat(currentAccount, choice.chat);
            if (choice.chat == null) setText(choice.title, "", checked, divider);
            getAnimatedTextView().setTextColor(getThemedColor(choice.chat == null
                    ? Theme.key_windowBackgroundWhiteGrayText2 : Theme.key_windowBackgroundWhiteBlackText));
            setEnabled(true);
            setClickable(true);
            setFocusable(true);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        }

        private void snapCheck(boolean checked) {
            getCheckBoxRound().getCheckBoxBase().cancelCheckAnimator();
            setChecked(checked, false);
            getCheckBoxRound().getCheckBoxBase().setProgress(checked ? 1f : 0f);
        }

        void clear() {
            cancelPendingInputEvents();
            setPressed(false);
            if (bound != null) bindUserOrChat(currentAccount, null);
            bound = null;
            setTag(null);
            setNeedDivider(false);
            snapCheck(false);
            setEnabled(false);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        }
    }
}
