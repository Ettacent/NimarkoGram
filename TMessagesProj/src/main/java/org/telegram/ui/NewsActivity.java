/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.os.Build;
import android.os.SystemClock;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

import androidx.recyclerview.widget.RecyclerView;

import app.nimarkogram.messenger.notifications.InAppNotifications;
import app.nimarkogram.messenger.notifications.NotificationInlinePanel;
import app.nimarkogram.messenger.notifications.NotificationListGlassSource;
import app.nimarkogram.messenger.notifications.NotificationListInset;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FeedReports;
import org.telegram.messenger.FeedTelemetry;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;

import org.telegram.messenger.Utilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_feed;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.SimpleActionBarMenuItem;
import org.telegram.ui.Components.blur3.drawable.color.impl.BlurredBackgroundProviderImpl;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import org.telegram.utils.glass.source.GlassSourceRenderNode;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.FeedCategoriesCell;
import org.telegram.ui.Cells.FeedItemCell;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.FormattedDateSpan;
import org.telegram.ui.Components.URLSpanUserMention;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProviderThemed;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;
import org.telegram.ui.Components.FilterTabsView;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.FragmentSearchField;
import org.telegram.ui.Components.FeedRefreshLayout;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.RecyclerAnimationScrollHelper;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider;
import org.telegram.ui.Components.ViewPagerFixed;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;

public class NewsActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate, NotificationCenter.NotificationCenterDelegate, WindowAnimatedInsetsProvider.Listener {

    private final boolean awaitingAccess;

    public NewsActivity() { this(false); }

    NewsActivity(boolean awaitingAccess) {
        this.awaitingAccess = awaitingAccess;
    }

    boolean isAwaitingAccess() { return awaitingAccess; }

    private boolean hasOfficialNewsAccess() {
        return !awaitingAccess && getMessagesController().newsFeedAllowed();
    }

    private GlassSourceColor saveInterestsBlurSource;
    private MainTabsActivity newsModeHost;
    private boolean modeParked, refreshAddedOnReturn;
    private long newsNotificationOwner;
    private long newsNotificationSession = -1;
    private int newsNotificationReservation;
    private NotificationListGlassSource newsNotificationGlass;

    public void setNewsModeHost(MainTabsActivity host) {
        newsModeHost = host;
    }


    public boolean canChangeNewsMode() {
        return !modeParked && !searching && !isPaused() && !FeedReports.hasDialog(this)
                && (pager == null || !pager.isPageTransitionRunning());
    }

    public boolean openNewsTabSearch() {
        if (!hasOfficialNewsAccess() || newsModeHost == null || modeParked || isPaused() || searching || searchField == null
                || getParentLayout() == null || getParentLayout().getLastFragment() != newsModeHost
                || newsModeHost.getCurrentVisibleFragment() != this || FeedReports.hasDialog(this)) return false;
        openSearch();
        return searching;
    }

    public void setModeParked(boolean value) {
        if (modeParked == value) return;
        modeParked = value;
        AndroidUtilities.cancelRunOnUIThread(telemetryTick);
        if (value) {
            releaseInAppNotificationPanel();
            if (wasSelected && timed != null && hasOfficialNewsAccess()) timed.end();
            wasSelected = false;
            for (FeedReports.Reads r : reads) if (r != null) r.tracker.setActive(false);
        } else if (!isFinished) {
            if (refreshAddedOnReturn) {
                refreshAddedOnReturn = false;
                if (feeds[1].loaded || pager != null && pager.getCurrentPosition() == 1) loadFeed(1, true, false);
            }
            if (timed != null && hasOfficialNewsAccess()) AndroidUtilities.runOnUIThread(telemetryTick, 100);
        }
    }

    public void refreshNewsModeSelector() {
        if (fragmentView == null || simpleActionBar == null) return;
        simpleActionBar.setMirrorBrowseMenu(newsModeHost != null && simpleActionBar.getBackButtonDrawable() == null);
        if (modeToggle != null) modeToggle.setShown(hasOfficialNewsAccess() && !searching, false);
    }


    @Override
    public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        try {
            if (saveInterestsBlurSource != null) {
                saveInterestsBlurSource.setColor(getThemedColor(Theme.key_windowBackgroundWhite));
            }
            if (searchField != null) searchField.updateColors();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
    private static final int PAGE_SIZE = 30;
    private static final int RETRY = -1;
    private static final int RETRY_CATEGORIES = -2;
    private static final int ADDED = 1, SEARCH = 2;
    private static final int MODE_TOGGLE = 1;
    private static final String EXPANDED_KEY = "news_expanded";
    private static final float MORPH_STIFFNESS = 460f;
    private final FeedState[] feeds = {new FeedState(), new FeedState(), new FeedState()};
    private final ArrayList<TL_feed.InterestCategory> categories = new ArrayList<>();
    private final HashSet<Integer> selectedCategories = new HashSet<>();
    private final HashSet<Integer> savedCategories = new HashSet<>();
    private boolean savingCategories, destroyed, categoriesLoading, categoriesError, categoriesSaved;
    private ViewPagerFixed pager;
    private View accessNotice;
    private FilterTabsView tabs;
    private FragmentSearchField searchField;
    private float searchFieldOpen;
    private ValueAnimator searchFieldAnimator;
    private int navigationBarHeight;
    private ProfileActivity.Button2 saveInterestsPill;
    private ButtonWithCounterView saveInterestsButton;
    private Boolean saveInterestsPillVisible;
    private View headerFade;
    private SimpleActionBarMenuItem modeToggle;
    private boolean searching, searchResultsVisible;
    private int imeHeight, targetImeHeight;
    private String searchQuery = "";
    private Runnable searchRunnable;
    private SimpleActionBarMenu headerMenu;
    private boolean expandedMode = MessagesController.getGlobalMainSettings().getBoolean(EXPANDED_KEY, false);
    private final MorphValue mode = new MorphValue(expandedMode ? 1f : 0f, expandedMode ? 1f : 0f);
    private final HashMap<String, MorphValue> rowModes = new HashMap<>();
    private final HashMap<String, MorphValue> showMore = new HashMap<>();
    private final Anchor[] anchors = new Anchor[3];
    private final FeedReports.Reads[] reads = new FeedReports.Reads[3];
    private final Runnable telemetryTick = this::telemetryTick;
    private FeedTelemetry.Timed timed;
    private String timedLink;
    private boolean wasSelected;

    private static class FeedState {
        final ArrayList<Object> items = new ArrayList<>();
        final HashSet<String> messageKeys = new HashSet<>();
        final IdentityHashMap<MessageObject, ArrayList<MessageObject>> albums = new IdentityHashMap<>();
        final HashMap<String, FeedTelemetry.Attribution> recs = new HashMap<>();
        final HashMap<String, Integer> postIds = new HashMap<>();
        UniversalRecyclerView list;
        int stockNotificationTop = -1;
        NotificationListInset notificationInset;

        void setList(UniversalRecyclerView list) {
            if (notificationInset != null) notificationInset.release();
            notificationInset = null;
            stockNotificationTop = -1;
            this.list = list;
        }
        RecyclerAnimationScrollHelper scrollHelper;
        FeedRefreshLayout refreshLayout;
        View emptyView;
        int caughtUpMessage = Utilities.random.nextInt(3);
        boolean loading, loaded, endReached, error, refreshPending, refreshPendingToTop, refreshing, retryRefresh, retryToTop;
        boolean appendAwaitingScroll;
        TL_feed.FeedPosition offset, readPosition;
        Runnable readRunnable;
    }

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        newsNotificationOwner = getUserConfig().getClientUserId();
        newsNotificationSession = InAppNotifications.session(currentAccount);
        if (!hasOfficialNewsAccess()) {
            for (FeedState state : feeds) state.loaded = state.endReached = true;
            return true;
        }
        timed = FeedReports.timed(currentAccount);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.channelNewsUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.didReceiveNewMessages);
        for (int i = 0; i < reads.length; i++) reads[i] = new FeedReports.Reads(currentAccount, surface(i));
        AndroidUtilities.runOnUIThread(telemetryTick, 100);
        FeedReports.resume(currentAccount);
        return true;
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (!hasOfficialNewsAccess()) return;
        if (id == NotificationCenter.channelNewsUpdated) {
            if (modeParked) refreshAddedOnReturn = true;
            else loadFeed(1, true, false);
        } else if (id == NotificationCenter.didReceiveNewMessages) {
            long dialogId = (Long) args[0];
            if ((Boolean) args[2] || (Integer) args[3] != 0 || dialogId >= 0) return;
            TLRPC.Chat chat = getMessagesController().getChat(-dialogId);
            if (!ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isNotInChat(chat)) return;
            FeedState state = feeds[1];
            if (!state.loaded || state.loading && state.refreshing) return;
            ArrayList<MessageObject> messages = (ArrayList<MessageObject>) args[1];
            boolean atTop = state.list != null && !state.list.canScrollVertically(-1);
            int added = 0;
            for (MessageObject messageObject : messages) {
                TLRPC.Message message = messageObject.messageOwner;
                if (message == null || message.id <= 0 || message instanceof TLRPC.TL_messageService) continue;
                if (addMessage(state, message, 0)) added++;
            }
            if (added > 0) {
                update(state);
                if (atTop) state.list.scrollToPosition(0);
            }
        }
    }

    @Override
    public View createView(Context context) {
        releaseInAppNotificationPanel();
        searching = searchResultsVisible = false;
        searchQuery = "";
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == MODE_TOGGLE) setExpandedMode(!expandedMode);
            }
        });
        SimpleActionBarMenu menu = simpleActionBar.createMenu();
        headerMenu = menu;
        modeToggle = menu.addItem(MODE_TOGGLE, expandedMode ? R.drawable.news_compact : R.drawable.news_expanded);
        updateModeToggle(false);
        FrameLayout root = new FrameLayout(context) {
            @Override protected boolean drawChild(android.graphics.Canvas canvas, View child, long time) {
                if (sourceToolbarDrawnByHost && child == simpleActionBar) return false;
                return super.drawChild(canvas, child, time);
            }

            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                updateListPaddings();
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
            @Override public boolean dispatchTouchEvent(MotionEvent ev) {
                if (timed != null && hasOfficialNewsAccess()) {
                    for (FeedReports.Reads r : reads) r.tracker.userActivity();
                    timed.touch(ev.getDownTime());
                }
                return super.dispatchTouchEvent(ev);
            }
            @Override public boolean dispatchGenericMotionEvent(MotionEvent ev) {
                if (timed != null && hasOfficialNewsAccess() && ev.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    for (FeedReports.Reads r : reads) r.tracker.userActivity();
                }
                return super.dispatchGenericMotionEvent(ev);
            }
            @Override public boolean dispatchKeyEvent(KeyEvent event) {
                if (timed != null && hasOfficialNewsAccess()) for (FeedReports.Reads r : reads) r.tracker.userActivity();
                return super.dispatchKeyEvent(event);
            }
        };
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            androidx.core.graphics.Insets system = AndroidUtilities.getDefaultWindowInsets(insets, false);
            navigationBarHeight = system.bottom;
            targetImeHeight = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            view.setPadding(system.left, view.getPaddingTop(), system.right, 0);
            updateInterestsButton(false);
            view.post(() -> {
                WindowAnimatedInsetsProvider provider = LaunchActivity.instance != null ? LaunchActivity.instance.getRootAnimatedInsetsListener() : null;
                if (provider == null || !provider.hasActiveAnimations()) setImeHeight(targetImeHeight);
            });
            return WindowInsetsCompat.CONSUMED;
        });
        ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite, getResourceProvider());
        fragmentView = root;
        if (LaunchActivity.instance != null) {
            LaunchActivity.instance.getRootAnimatedInsetsListener().subscribeToWindowInsetsAnimation(this);
        }
        pager = new ViewPagerFixed(context) {
            @Override protected boolean sharesSwipeEdgesWithParent() {
                return true;
            }

            @Override protected long getManualScrollDuration() {
                return 220;
            }

            @Override protected boolean canGrabManualScroll() {
                return true;
            }

            @Override public void onTabAnimationUpdate(boolean manual) {
                super.onTabAnimationUpdate(manual);
                syncTabs();
                updateSearchField();
            }
            @Override public void onStartTracking() {
                super.onStartTracking();
                closeEmptySearch();
            }
            @Override protected boolean canScrollForward(MotionEvent e) {
                return !isRowSwipeCandidate(true) && super.canScrollForward(e);
            }
            @Override protected boolean canScrollBackward(MotionEvent e) {
                return !isRowSwipeCandidate(false) && super.canScrollBackward(e);
            }
        };
        pager.setAllowDisallowInterceptTouch(false);
        if (newsModeHost != null) {
            pager.setAdjacentGesture(new ViewPagerFixed.AdjacentGesture() {
                @Override public boolean acceptsPagerEdge(int page, boolean forward, MotionEvent event) {
                    return page == (forward ? 1 : 0) && !searching && !modeParked && !isPaused()
                            && !isRowSwipeCandidate(forward) && !FeedReports.hasDialog(NewsActivity.this)
                            && newsModeHost != null && newsModeHost.canContinueNewsSwipe(NewsActivity.this, forward);
                }

                @Override public boolean enterFromPager(MotionEvent event, float overflowX, android.view.VelocityTracker history) {
                    return newsModeHost != null && newsModeHost.continueNewsSwipe(NewsActivity.this, event, overflowX, history);
                }
            });
        }
        pager.setAdapter(new ViewPagerFixed.Adapter() {
            @Override public int getItemCount() { return 2; }
            @Override public int getItemViewType(int position) { return position; }
            @Override public View createView(int viewType) {
                FeedState state = feeds[viewType];
                state.setList(createFeedList(context, viewType));
                state.scrollHelper = null;
                state.refreshLayout = new FeedRefreshLayout(context, state.list, resourceProvider, () -> {
                    loadFeed(viewType, true);
                    if (viewType == 0) loadCategories();
                });
                state.refreshLayout.setIndicatorGlass(getBaseSimpleGlass().factory, BlurredBackgroundProviderImpl.topPanelTabs(resourceProvider));
                return state.refreshLayout;
            }
            @Override public void bindView(View view, int position, int viewType) {
                feeds[position].list.adapter.update(false);
                if (!feeds[position].loaded) loadFeed(position, false);
            }
        });
        root.addView(pager, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
        accessNotice = awaitingAccess ? createEmptyFeedView(context, 0) : null;
        if (accessNotice != null) {
            root.addView(accessNotice, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        feeds[SEARCH].setList(createFeedList(context, SEARCH));
        feeds[SEARCH].list.setAlpha(0f);
        feeds[SEARCH].list.setVisibility(View.GONE);
        root.addView(feeds[SEARCH].list, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        getBaseSimpleGlass().setViews(root, pager, simpleActionBar, resourceProvider);
        simpleActionBar.setButtonsGlassColorProvider(BlurredBackgroundProviderImpl.topPanel(resourceProvider));
        getBaseSimpleGlass().setCapture((canvas, position) -> {
            for (FeedState state : feeds) {
                UniversalRecyclerView list = state.list;
                if (list == null || !list.isAttachedToWindow() || list.getVisibility() != View.VISIBLE || list.getAlpha() <= 0f) continue;
                Blur3Utils.captureRelativeParent(list, canvas, position, list, root);
            }
            if (accessNotice != null && accessNotice.getVisibility() == View.VISIBLE && accessNotice.getAlpha() > 0) {
                Blur3Utils.captureRelativeParent((c, r) -> accessNotice.draw(c), canvas, position,
                        accessNotice, root, Math.round(255 * accessNotice.getAlpha()));
            }
        });
        getBaseSimpleGlass().setClipView(null);
        headerFade = new HeaderFade(context) {
            private final Paint fadePaint = new Paint();
            private int fadeColor, fadeHeight;
            @Override protected void onDraw(Canvas canvas) {
                int color = getThemedColor(Theme.key_windowBackgroundWhite);
                if (fadePaint.getShader() == null || fadeColor != color || fadeHeight != getHeight()) {
                    fadeColor = color;
                    fadeHeight = getHeight();
                    int alpha = Color.alpha(color);
                    fadePaint.setShader(new LinearGradient(0, Math.max(0, getHeight() - dp(60)), 0, getHeight(), new int[] {
                        ColorUtils.setAlphaComponent(color, 0xE8 * alpha / 285),
                        ColorUtils.setAlphaComponent(color, 0xB0 * alpha / 285),
                        ColorUtils.setAlphaComponent(color, 0x60 * alpha / 285),
                        ColorUtils.setAlphaComponent(color, 0),
                    }, null, Shader.TileMode.CLAMP));
                }
                canvas.drawRect(0, 0, getWidth(), getHeight(), fadePaint);
            }
        };
        headerFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        root.addView(headerFade, root.indexOfChild(simpleActionBar), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 0, Gravity.TOP));
        searchField = createSearchField(context);
        root.addView(searchField, root.indexOfChild(headerFade), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, DialogsActivity.SEARCH_FIELD_HEIGHT, Gravity.TOP, 7, 0, 7, 0));
        simpleActionBar.setBackground(null);
        if (awaitingAccess) {
            searchField.setVisibility(View.GONE);
            pager.setVisibility(View.INVISIBLE);
            simpleActionBar.setTitle(getString(R.string.NM_BT_News));
            tabs = null;
        } else {
            tabs = createTabs(context);
            simpleActionBar.addView(tabs, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        }
        GlassSourceColor source = saveInterestsBlurSource = new GlassSourceColor();
        source.setColor(getThemedColor(Theme.key_windowBackgroundWhite));
        BlurredBackgroundDrawableViewFactory factory = new BlurredBackgroundDrawableViewFactory(source);
        saveInterestsPill = new ProfileActivity.Button2(context);
        BlurredBackgroundDrawable background = factory.create(saveInterestsPill,
                new BlurredBackgroundColorProviderThemed(resourceProvider, Theme.key_windowBackgroundWhite));
        background.setPadding(dp(8));
        background.setRadius(dp(22));
        saveInterestsPill.setBackground(background);
        ScaleStateListAnimator.apply(saveInterestsPill, .02f, 1.2f);
        saveInterestsButton = new ButtonWithCounterView(context, resourceProvider);
        saveInterestsButton.setUseWrapContent(true);
        saveInterestsButton.setPadding(dp(16), 0, dp(16), 0);
        saveInterestsButton.setRoundRadius(19);
        saveInterestsButton.setText(getString(R.string.NewsSaveInterests), false);
        saveInterestsButton.setShowZero(true);
        saveInterestsButton.setStateListAnimator(null);
        saveInterestsPill.addView(saveInterestsButton, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        saveInterestsPill.setOnClickListener(v -> saveCategories());
        root.addView(saveInterestsPill, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 60, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        updateInterestsButton(false);
        loadCategories();
        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override public int getBottomOffset(int tag) {
                return navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS + (isInterestsButtonVisible() ? 60 : 0));
            }
        });
        refreshNewsModeSelector();
        return root;
    }

    private UniversalRecyclerView createFeedList(Context context, int page) {
        FeedState state = feeds[page];
        FeedList list = new FeedList(context, page, (items, adapter) -> {
            if (awaitingAccess && page != SEARCH || page == SEARCH && TextUtils.isEmpty(searchQuery)) return;
            for (Object object : state.items) {
                if (object instanceof MessageObject) {
                    MessageObject message = (MessageObject) object;
                    items.add(FeedItemCell.Factory.of(message, state.albums.get(message)));
                }
                else {
                    if (!categories.isEmpty()) items.add(FeedCategoriesCell.Factory.of(categories, selectedCategories, this::toggleCategory));
                    else if (categoriesError) items.add(UItem.asButton(RETRY_CATEGORIES, getString(R.string.Retry)));
                }
            }
            if ((page == SEARCH || !state.refreshing) && (state.loading || !state.loaded)) {
                for (int i = 0; i < (state.items.isEmpty() ? 3 : 1); i++) items.add(UItem.asFlicker(-10 - i, FlickerLoadingView.FEED_ITEM));
            } else if (state.error) {
                items.add(UItem.asButton(RETRY, getString(R.string.Retry)));
            } else if (!state.loading && state.loaded && (items.isEmpty() || state.endReached && page != SEARCH)) {
                if (state.emptyView == null) state.emptyView = page == SEARCH ? createEmptySearchView(context) : createEmptyFeedView(context, state.caughtUpMessage);
                if (items.isEmpty()) {
                    items.add(UItem.asFullscreenCustom(state.emptyView, 0, true));
                } else {
                    items.get(items.size() - 1).hideDivider = true;
                    items.add(UItem.asCustom(state.emptyView, LayoutHelper.WRAP_CONTENT));
                }
            }
            if (!items.isEmpty()) {
                items.get(items.size() - 1).hideDivider = true;
            }
        }, (item, view, position, x, y) -> {
            if (item.object instanceof MessageObject) {
                MessageObject message = (MessageObject) item.object;
                FeedItemCell cell = view instanceof FeedItemCell ? (FeedItemCell) view : null;
                int galleryIndex = cell != null ? cell.getGalleryIndexAt(x, y) : -1;
                if (galleryIndex >= 0) openGallery(page, cell, galleryIndex);
                else if (cell != null && cell.isCut()) revealMore(page, message);
                else openMessage(page, message);
            }
            else if (item.id == RETRY) loadFeed(page, state.retryRefresh, state.retryToTop);
            else if (item.id == RETRY_CATEGORIES) loadCategories();
        }, (item, view, position, x, y) -> {
            if (!(item.object instanceof MessageObject) || !(view instanceof FeedItemCell)) return false;
            showPostMenu(page, (FeedItemCell) view, (MessageObject) item.object, (ArrayList<MessageObject>) item.object2);
            return true;
        });
        list.setClipToPadding(false);
        list.setPadding(0, getHeaderHeight(), 0, getListBottomPadding(page));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_DRAGGING) return;
                anchors[page] = null;
                if (page != SEARCH) closeEmptySearch();
                else if (getParentActivity() != null) AndroidUtilities.hideKeyboard(getParentActivity().getCurrentFocus());
            }
            @Override public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (page != SEARCH) updateSearchField();
                if (dy > 0) state.appendAwaitingScroll = false;
                if (dy >= 0 && !state.appendAwaitingScroll && !state.error
                        && list.layoutManager.findLastVisibleItemPosition() >= list.adapter.getItemCount() - 5) loadFeed(page, false);
                if (page == 1) markVisibleRead(state);
                updateReads(page);
            }
        });
        return list;
    }

    private View createEmptySearchView(Context context) {
        RLottieImageView sticker = new RLottieImageView(context);
        sticker.setAnimation(R.raw.utyan_empty, 130, 130);
        sticker.playAnimation();

        TextView title = new TextView(context);
        title.setText(getString(R.string.SearchEmptyViewTitle2));
        title.setTextSize(20);
        title.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(title, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        title.setGravity(Gravity.CENTER);

        TextView subtitle = new TextView(context);
        subtitle.setText(getString(R.string.SearchEmptyViewFilteredSubtitle2));
        subtitle.setTextSize(14);
        ThemeBind.textColor(subtitle, Theme.key_windowBackgroundWhiteGrayText, getResourceProvider());
        subtitle.setGravity(Gravity.CENTER);

        LinearLayout content = new LinearLayout(context) {
            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int available = MeasureSpec.getSize(heightMeasureSpec);
                if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                    int textWidth = MeasureSpec.makeMeasureSpec(Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight()), MeasureSpec.AT_MOST);
                    int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                    title.measure(textWidth, unspecified);
                    subtitle.measure(textWidth, unspecified);
                    int size = Math.min(dp(130), available - getPaddingTop() - getPaddingBottom() - title.getMeasuredHeight() - subtitle.getMeasuredHeight() - dp(8 + 16));
                    LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) sticker.getLayoutParams();
                    int visibility = size < dp(56) ? View.GONE : View.VISIBLE;
                    if (sticker.getVisibility() != visibility) sticker.setVisibility(visibility);
                    params.width = params.height = Math.max(0, size);
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(24), dp(12), dp(24), dp(12));
        content.addView(sticker, LayoutHelper.createLinear(130, 130, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 16));
        content.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
        return content;
    }

    private void setSearching(boolean value) {
        if (searching == value) return;
        if (value && newsModeHost != null) newsModeHost.finishNewsModeMotion();
        searching = value;
        refreshNewsModeSelector();
        if (!value) search("");
        animateSearchField(value);
    }

    private void openSearch() {
        if (searchField == null || !hasOfficialNewsAccess()) return;
        setSearching(true);
        searchField.setCloseButtonVisible(true);
        if (!searchField.editText.isFocused()) searchField.editText.requestFocus();
        AndroidUtilities.showKeyboard(searchField.editText);
    }

    private void closeSearch() {
        if (searchField == null || !searching) return;
        searchField.post(searchField::jumpDrawablesToCurrentState);
        searchField.editText.getText().clear();
        AndroidUtilities.hideKeyboard(searchField.editText);
        searchField.editText.clearFocus();
        searchField.setCloseButtonVisible(false);
        setSearching(false);
    }

    private NewsModeToggleIcon modeToggleIcon;

    private void updateModeToggle(boolean animated) {
        if (modeToggle == null) return;
        modeToggle.setContentDescription(getString(expandedMode ? R.string.NewsCompact : R.string.NewsExpanded));
        ImageView view = modeToggle.getIconView();
        if (view == null) return;
        if (modeToggleIcon == null || view.getDrawable() != modeToggleIcon) {
            if (modeToggleIcon != null) modeToggleIcon.release();
            modeToggleIcon = new NewsModeToggleIcon(view);
            view.setImageDrawable(modeToggleIcon);
        }
        boolean play = animated && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled());
        modeToggleIcon.show(expandedMode, play);
    }

    private int getHeaderHeight() {
        if (simpleActionBar == null) return ActionBar.getCurrentActionBarHeight();
        return (simpleActionBar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0) + ActionBar.getCurrentActionBarHeight() + simpleActionBar.getExtraHeight();
    }

    public boolean isNewsNotificationPageTransitionRunning() {
        return pager != null && pager.isPageTransitionRunning();
    }

    @Override public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        if (destroyed || isFinished || isPaused() || modeParked || isInPreviewMode()
                || !(fragmentView instanceof FrameLayout root) || !root.isAttachedToWindow() || !root.isShown()
                || simpleActionBar == null || pager == null || currentAccount != UserConfig.selectedAccount
                || !InAppNotifications.isCurrent(currentAccount, newsNotificationOwner, newsNotificationSession)
                || LaunchActivity.getLastFragmentIncludeMainTabs() != this
                || isNewsNotificationPageTransitionRunning()
                || newsModeHost != null && newsModeHost.isNewsSourceTransitionRunningForNotifications()) return null;
        if (notificationInlinePanel == null || notificationInlinePanel.getParent() != root) {
            releaseInAppNotificationPanel();
            notificationInlinePanel = new NotificationInlinePanel(this, root).floatingNotice()
                    .withExactOverlayAnchor(this::getNewsNotificationTop)
                    .withCompactReservation(this::setNewsNotificationReservation, this::updateNewsNotificationInsets);
        }
        return notificationInlinePanel;
    }

    @Override public BlurredBackgroundDrawableViewFactory getNotificationGlassFactory() {
        if (Build.VERSION.SDK_INT < 31 || !SharedConfig.chatBlurEnabled()
                || notificationInlinePanel == null || !notificationInlinePanel.isAttachedToWindow()
                || !(fragmentView instanceof FrameLayout root) || pager == null || feeds[SEARCH].list == null) return null;
        if (newsNotificationGlass == null) {
            View[] sources = accessNotice == null ? new View[]{pager, feeds[SEARCH].list}
                    : new View[]{pager, accessNotice, feeds[SEARCH].list};
            newsNotificationGlass = new NotificationListGlassSource(root, sources);
        }
        return newsNotificationGlass.update(notificationInlinePanel, getResourceProvider());
    }

    @Override protected void releaseInAppNotificationPanel() {
        super.releaseInAppNotificationPanel();
        newsNotificationGlass = null;
        setNewsNotificationReservation(0);
    }

    @Override public void onBecomeFullyHidden() {
        releaseInAppNotificationPanel();
        super.onBecomeFullyHidden();
    }

    @Override public void onRemoveFromParent() {
        releaseInAppNotificationPanel();
        super.onRemoveFromParent();
    }

    private static final float NEWS_TABS_GLASS_PADDING = 6.666f;
    private final RectF newsNotificationControlBounds = new RectF();

    private static boolean isVisibleNewsNotificationControl(View view) {
        return view != null && view.getVisibility() == View.VISIBLE && view.getAlpha() > 0f && view.getHeight() > 0;
    }

    private float getNewsNotificationToolbarBottom() {
        if (simpleActionBar == null || simpleActionBar.getHeight() <= 0) return getHeaderHeight();
        float bottom = 0f;
        if (isVisibleNewsNotificationControl(headerMenu) && modeToggle != null) {
            simpleActionBar.getMenuItemGlassRect(modeToggle, newsNotificationControlBounds);
            bottom = newsNotificationControlBounds.bottom;
        }
        if (isVisibleNewsNotificationControl(tabs)) {
            bottom = Math.max(bottom, tabs.getY() + tabs.getHeight() - dp(NEWS_TABS_GLASS_PADDING));
        }
        View back = simpleActionBar.getBackButton();
        if (isVisibleNewsNotificationControl(back)) {
            bottom = Math.max(bottom, back.getY() + back.getHeight() * (1f + back.getScaleY()) / 2f);
        }
        if (bottom <= 0f && (searchFieldOpen < 1f || !isVisibleNewsNotificationControl(searchField))) {
            bottom = simpleActionBar.getHeight();
        }
        return simpleActionBar.getY() + bottom;
    }

    private int getNewsNotificationTop() {
        float bottom = getNewsNotificationToolbarBottom();
        if (isVisibleNewsNotificationControl(searchField)) {
            bottom = Math.max(bottom, searchField.getY() + searchField.getHeight() - searchField.getPaddingBottom());
        }
        int panelPadding = notificationInlinePanel == null ? dp(4) : notificationInlinePanel.getPaddingTop();
        return Math.max(0, (int) Math.ceil(bottom) + dp(8) - panelPadding);
    }

    private void setNewsNotificationReservation(int height) {
        if (newsNotificationReservation == height) return;
        newsNotificationReservation = height;
        updateNewsNotificationInsets();
    }

    private void updateNewsNotificationInsets() {
        final int top = newsNotificationReservation > 0 ? getNewsNotificationTop() : 0;
        final float visibility = notificationInlinePanel != null ? notificationInlinePanel.getLayoutVisibility() : 0f;
        for (int i = 0; i < feeds.length; i++) {
            FeedState state = feeds[i];
            if (state.list == null || state.stockNotificationTop < 0) continue;
            if (newsNotificationReservation > 0) {
                if (state.notificationInset == null) {
                    if (state.list.getVisibility() != View.VISIBLE || state.list.canScrollVertically(-1)) continue;
                    state.notificationInset = new NotificationListInset(state.list);
                }
                int localTop = top - (i != SEARCH && pager != null ? Math.round(pager.getY()) : 0);
                state.notificationInset.apply(newsNotificationReservation, localTop, visibility);
            } else if (state.notificationInset != null) {
                state.notificationInset.release();
                state.notificationInset = null;
            }
            if (state.refreshLayout != null) state.refreshLayout.setIndicatorTop(state.list.getPaddingTop());
        }
        updateAccessNoticeInsets();
    }

    private void updateAccessNoticeInsets() {
        UniversalRecyclerView browse = feeds[0].list;
        if (accessNotice == null || browse == null) return;
        int top = getHeaderHeight();
        int bottom = browse.getPaddingBottom();
        if (accessNotice.getPaddingTop() != top || accessNotice.getPaddingBottom() != bottom) {
            accessNotice.setPadding(0, top, 0, bottom);
        }
    }

    private void updateListPaddings() {
        int top = getHeaderHeight();
        for (int i = 0; i < feeds.length; i++) {
            FeedState state = feeds[i];
            int listTop = (i == SEARCH ? getSearchFieldOpenTop() : getSearchFieldTop()) + dp(DialogsActivity.SEARCH_FIELD_HEIGHT);
            if (state.list != null && state.stockNotificationTop != listTop) {
                if (state.notificationInset != null) state.notificationInset.release();
                state.stockNotificationTop = listTop;
                state.list.setPadding(0, listTop, 0, state.list.getPaddingBottom());
            }
        }
        updateAccessNoticeInsets();
        updateSearchField();
        if (headerFade != null && headerFade.getLayoutParams().height != top + dp(8)) {
            headerFade.getLayoutParams().height = top + dp(8);
            headerFade.requestLayout();
        }
    }

    private void closeEmptySearch() {
        if (searching && TextUtils.isEmpty(searchQuery)) closeSearch();
    }

    private void setImeHeight(int height) {
        if (imeHeight == height) return;
        imeHeight = height;
        updateInterestsButton(false);
    }

    @Override public View getAnimatedInsetsTargetView() {
        return fragmentView;
    }

    @Override public void onAnimatedInsetsChanged(View view, WindowInsetsCompat insets) {
        setImeHeight(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom);
    }

    @Override public void onAnimatedInsetsFinished() {
        setImeHeight(targetImeHeight);
    }

    private void updateSearchResultsVisible() {
        boolean visible = searching && !TextUtils.isEmpty(searchQuery);
        if (searchResultsVisible == visible) return;
        searchResultsVisible = visible;
        UniversalRecyclerView results = feeds[SEARCH].list;
        animateVisible(pager, !visible, 1f);
        if (accessNotice != null) animateVisible(accessNotice, !visible, 1f);
        animateVisible(results, visible, 1f);
        if (visible) results.scrollToPosition(0);
    }

    private static void animateVisible(View view, boolean visible, float hiddenScale) {
        view.animate().cancel();
        if (visible) view.setVisibility(View.VISIBLE);
        view.animate().alpha(visible ? 1f : 0f).scaleX(visible ? 1f : hiddenScale).scaleY(visible ? 1f : hiddenScale)
                .setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                .withEndAction(visible ? null : () -> view.setVisibility(View.GONE)).start();
    }

    private void search(String query) {
        if (query.equals(searchQuery)) return;
        searchQuery = query;
        FeedState state = feeds[SEARCH];
        if (searchRunnable != null) AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        searchRunnable = null;
        state.items.clear();
        state.messageKeys.clear();
        state.albums.clear();
        state.recs.clear();
        state.postIds.clear();
        state.emptyView = null;
        state.loaded = false;
        state.error = false;
        state.endReached = false;
        state.appendAwaitingScroll = false;
        state.refreshPending = state.refreshPendingToTop = false;
        update(state);
        updateSearchResultsVisible();
        if (TextUtils.isEmpty(query)) return;
        AndroidUtilities.runOnUIThread(searchRunnable = () -> {
            searchRunnable = null;
            loadFeed(SEARCH, true);
        }, 500);
    }

    @Override public boolean onBackPressed(boolean invoked) {
        if (searching) {
            if (invoked) closeSearch();
            return false;
        }
        return super.onBackPressed(invoked);
    }

    private View createEmptyFeedView(Context context, int message) {
        FrameLayout empty = new FrameLayout(context);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        empty.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        BackupImageView sticker = new BackupImageView(context);
        content.addView(sticker, LayoutHelper.createLinear(130, 130, Gravity.CENTER_HORIZONTAL));
        MediaDataController.getInstance(currentAccount).setPlaceholderImage(sticker, "UtyaDuck", "😎", "130_130");

        TextView title = new TextView(context);
        title.setText(getString(awaitingAccess ? R.string.NM_NewsAwaitingAccessTitle : message == 1 ? R.string.NewsCaughtUpTitleScroll : message == 2 ? R.string.NewsCaughtUpTitleHeadlines : R.string.NewsCaughtUpTitle));
        title.setTextSize(20);
        title.setTypeface(AndroidUtilities.bold());
        ThemeBind.textColor(title, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        title.setGravity(Gravity.CENTER);
        content.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 16, 0, 0));

        TextView subtitle = new TextView(context);
        subtitle.setText(getString(awaitingAccess ? R.string.NM_NewsAwaitingAccessText : message == 1 ? R.string.NewsCaughtUpSubtitleScroll : message == 2 ? R.string.NewsCaughtUpSubtitleHeadlines : R.string.NewsCaughtUpSubtitle));
        subtitle.setTextSize(14);
        ThemeBind.textColor(subtitle, Theme.key_windowBackgroundWhiteGrayText, getResourceProvider());
        subtitle.setGravity(Gravity.CENTER);
        content.addView(subtitle, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));
        return empty;
    }

    @Override public boolean isSupportEdgeToEdge() { return true; }

    @Override protected boolean useSimpleActionBar() { return true; }

    @Override public boolean clipsScrimUnderOccluders() { return true; }

    @Override public GlassSourceRenderNode getGlassSource() {
        return getBaseSimpleGlass().getGlassSource();
    }

    @Override public GlassSourceRenderNode getFrostedGlassSource() {
        return getBaseSimpleGlass().getFrostedGlassSource();
    }

    private void update(FeedState state) {
        if (state.list != null) state.list.adapter.update(true);
    }

    private void loadFeed(int page, boolean refresh) {
        loadFeed(page, refresh, refresh);
    }

    private void loadFeed(int page, boolean refresh, boolean moveToTop) {
        FeedState state = feeds[page];
        if (destroyed) return;
        if (state.loading) {
            state.refreshPending |= refresh;
            state.refreshPendingToTop |= refresh && moveToTop;
            return;
        }
        if (!refresh && state.endReached) return;
        if (page == SEARCH && TextUtils.isEmpty(searchQuery)) return;
        if (!hasOfficialNewsAccess()) {
            state.loaded = state.endReached = true;
            update(state);
            if (refresh && state.refreshLayout != null) state.refreshLayout.setRefreshing(false);
            return;
        }
        if (page == SEARCH && !refresh && (searchRunnable != null || !state.loaded)) return;
        String query = searchQuery;
        state.refreshing = refresh;
        state.retryRefresh = refresh;
        state.retryToTop = moveToTop;
        if (refresh && state.refreshLayout != null) state.refreshLayout.setRefreshing(true);
        state.loading = true;
        state.error = false;
        update(state);
        TLObject request;
        if (page == 0 || page == SEARCH) {
            TL_feed.TL_feed_getForYou req = new TL_feed.TL_feed_getForYou();
            req.limit = PAGE_SIZE;
            if (page == SEARCH) req.query = query;
            request = req;
        } else {
            TL_feed.TL_feed_getFeed req = new TL_feed.TL_feed_getFeed();
            req.limit = PAGE_SIZE;
            req.offset_position = refresh ? null : state.offset;
            request = req;
        }
        int requestId = getConnectionsManager().sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (destroyed || !hasOfficialNewsAccess()) return;
            state.loading = false;
            if (state.refreshPending) {
                state.refreshPending = false;
                boolean pendingToTop = state.refreshPendingToTop;
                state.refreshPendingToTop = false;
                loadFeed(page, true, pendingToTop);
                return;
            }
            if (page == SEARCH && !query.equals(searchQuery)) {
                if (!TextUtils.isEmpty(searchQuery) && searchRunnable == null) loadFeed(page, true);
                else update(state);
                return;
            }
            state.loaded = true;
            state.refreshing = false;
            if (refresh && (response instanceof TL_feed.ForYouFeed || response instanceof TL_feed.TL_feedMessages)) {
                state.items.clear();
                state.messageKeys.clear();
                state.albums.clear();
                state.recs.clear();
                state.postIds.clear();
                state.emptyView = null;
                state.caughtUpMessage = Utilities.random.nextInt(3);
                state.offset = null;
                state.endReached = false;
            }
            int count = 0, added = 0;
            if (response instanceof TL_feed.ForYouFeed) {
                TL_feed.ForYouFeed feed = (TL_feed.ForYouFeed) response;
                Long recommendation = (feed.flags & 1) != 0 ? feed.recommendation_id : null;
                cachePeers(feed.users, feed.chats);
                count = feed.items.size();
                int rank = 0;
                for (TL_feed.FeedItem item : feed.items) {
                    if (item instanceof TL_feed.TL_feedItemMessage) {
                        attribute(state, Collections.singletonList(((TL_feed.TL_feedItemMessage) item).message), new FeedTelemetry.Attribution(recommendation, ++rank, "preview"));
                        if (addMessage(state, ((TL_feed.TL_feedItemMessage) item).message)) added++;
                    } else if (item instanceof TL_feed.TL_feedItemMessageGroup) {
                        ArrayList<TLRPC.Message> group = ((TL_feed.TL_feedItemMessageGroup) item).messages;
                        if (group != null) attribute(state, group, new FeedTelemetry.Attribution(recommendation, ++rank, "preview"));
                        TLRPC.Message main = pickGroupMessage(group);
                        if (addMessage(state, main)) added++;
                        if (group != null) for (TLRPC.Message message : group) if (message != main) addMessage(state, message);
                    } else if (item instanceof TL_feed.TL_feedItemInterestCategories && page == 0 && !categoriesSaved && !hasCategories(state)) {
                        state.items.add(item);
                    }
                }
            } else if (response instanceof TL_feed.TL_feedMessages) {
                TL_feed.TL_feedMessages feed = (TL_feed.TL_feedMessages) response;
                cachePeers(feed.users, feed.chats);
                if (feed.read_max_position != null && isNewer(feed.read_max_position, state.readPosition)) state.readPosition = feed.read_max_position;
                count = feed.messages.size();
                for (TLRPC.Message message : feed.messages) if (addMessage(state, message)) added++;
                if (feed.min_position != null) {
                    state.offset = feed.min_position;
                } else if (!feed.messages.isEmpty()) {
                    TLRPC.Message last = feed.messages.get(feed.messages.size() - 1);
                    state.offset = new TL_feed.FeedPosition();
                    state.offset.date = last.date;
                    state.offset.peer = last.peer_id;
                    state.offset.id = last.id;
                }
            }
            final boolean notModified = response instanceof TL_feed.TL_feedMessagesNotModified;
            state.error = !notModified && !(response instanceof TL_feed.ForYouFeed || response instanceof TL_feed.TL_feedMessages);
            state.appendAwaitingScroll = notModified && !refresh;
            if (!state.error && !notModified) {
                state.endReached = page == 0 || page == SEARCH ? count == 0 : count < PAGE_SIZE || added == 0;
            }
            update(state);
            if (refresh && moveToTop && !state.error && state.list != null && !notModified) state.list.scrollToPosition(0);
            if (refresh && state.refreshLayout != null) state.refreshLayout.setRefreshing(false);
            if (page == 1 && state.list != null) state.list.post(() -> markVisibleRead(state));
        }));
        getConnectionsManager().bindRequestToGuid(requestId, classGuid);
    }

    @Override public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        if (newsModeHost != null) newsModeHost.prepareAdjacentNewsSourceAfterDraw(this);
    }

    @Override public void onParentTabAppear() {
        if (!awaitingAccess && !searchResultsVisible && pager != null && pager.getCurrentPosition() == 1) {
            markVisibleRead(feeds[1]);
        }
    }

    private void markVisibleRead(FeedState state) {
        if (destroyed || modeParked || state.list == null || !hasOfficialNewsAccess()) return;
        int first = state.list.layoutManager.findFirstVisibleItemPosition();
        int last = state.list.layoutManager.findLastVisibleItemPosition();
        if (first < 0) return;
        TLRPC.Message max = null;
        for (int i = first; i <= last; i++) {
            UItem item = state.list.adapter.getItem(i);
            if (item == null || !(item.object instanceof MessageObject)) continue;
            TLRPC.Message message = ((MessageObject) item.object).messageOwner;
            if (max == null || message.date > max.date || message.date == max.date && message.id > max.id) max = message;
        }
        if (max == null) return;
        TL_feed.FeedPosition position = new TL_feed.FeedPosition();
        position.date = max.date;
        position.peer = max.peer_id;
        position.id = max.id;
        if (!isNewer(position, state.readPosition)) return;
        state.readPosition = position;
        if (state.readRunnable != null) AndroidUtilities.cancelRunOnUIThread(state.readRunnable);
        AndroidUtilities.runOnUIThread(state.readRunnable = () -> {
            state.readRunnable = null;
            if (destroyed || modeParked || !hasOfficialNewsAccess()) return;
            TL_feed.TL_feed_readFeed req = new TL_feed.TL_feed_readFeed();
            req.max_position = state.readPosition;
            getConnectionsManager().sendRequest(req, (response, error) -> {
                if (response instanceof TLRPC.Updates) getMessagesController().processUpdates((TLRPC.Updates) response, false);
            });
        }, 500);
    }

    private static boolean isNewer(TL_feed.FeedPosition a, TL_feed.FeedPosition b) {
        return b == null || a.date > b.date || a.date == b.date && a.id > b.id;
    }

    private boolean addMessage(FeedState state, TLRPC.Message message) {
        return addMessage(state, message, -1);
    }

    private boolean addMessage(FeedState state, TLRPC.Message message, int index) {
        if (message == null || message instanceof TLRPC.TL_messageEmpty || message.peer_id == null) return false;
        String key = MessageObject.getDialogId(message) + ":" + message.id;
        if (!state.messageKeys.add(key)) return false;
        MessageObject messageObject = new MessageObject(currentAccount, message, false, false);
        if (state == feeds[SEARCH]) messageObject.setQuery(searchQuery);
        FeedTelemetry.keepLowest(state.postIds, readKey(message), message.id);
        if (message.grouped_id != 0 && addToAlbum(state, messageObject)) return true;
        if (index < 0) state.items.add(messageObject);
        else state.items.add(index, messageObject);
        return true;
    }

    private boolean addToAlbum(FeedState state, MessageObject messageObject) {
        long dialogId = messageObject.getDialogId(), groupId = messageObject.messageOwner.grouped_id;
        for (int i = 0; i < state.items.size(); i++) {
            Object object = state.items.get(i);
            if (!(object instanceof MessageObject)) continue;
            MessageObject main = (MessageObject) object;
            if (main.messageOwner.grouped_id != groupId || main.getDialogId() != dialogId) continue;
            ArrayList<MessageObject> album = state.albums.get(main);
            if (album == null) {
                album = new ArrayList<>();
                album.add(main);
            }
            album.add(messageObject);
            Collections.sort(album, (a, b) -> Integer.compare(a.getId(), b.getId()));
            if (TextUtils.isEmpty(main.messageOwner.message) && !TextUtils.isEmpty(messageObject.messageOwner.message)) {
                state.albums.remove(main);
                state.items.set(i, main = messageObject);
            }
            state.albums.put(main, album);
            return true;
        }
        return false;
    }

    private static TLRPC.Message pickGroupMessage(ArrayList<TLRPC.Message> messages) {
        if (messages == null || messages.isEmpty()) return null;
        for (TLRPC.Message message : messages) {
            if (message != null && !TextUtils.isEmpty(message.message)) return message;
        }
        return messages.get(0);
    }

    private boolean hasCategories(FeedState state) {
        for (Object item : state.items) if (item instanceof TL_feed.TL_feedItemInterestCategories) return true;
        return false;
    }

    private void cachePeers(ArrayList<TLRPC.User> users, ArrayList<TLRPC.Chat> chats) {
        getMessagesController().putUsers(users, false);
        getMessagesController().putChats(chats, false);
        getMessagesStorage().putUsersAndChats(users, chats, true, true);
    }

    private void loadCategories() {
        if (categoriesLoading || destroyed || !hasOfficialNewsAccess()) return;
        categoriesLoading = true;
        categoriesError = false;
        int id = getConnectionsManager().sendRequest(new TL_feed.TL_feed_getInterestCategories(), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (destroyed || !hasOfficialNewsAccess()) return;
            categoriesLoading = false;
            if (!(response instanceof TL_feed.TL_interestCategories)) {
                categoriesError = true;
                update(feeds[0]);
                return;
            }
            TL_feed.TL_interestCategories result = (TL_feed.TL_interestCategories) response;
            categories.clear();
            categories.addAll(result.categories);
            if (!savingCategories && selectedCategories.equals(savedCategories)) {
                selectedCategories.clear();
                selectedCategories.addAll(result.selected);
                savedCategories.clear();
                savedCategories.addAll(result.selected);
            }
            updateInterestsButton(false);
            update(feeds[0]);
        }));
        getConnectionsManager().bindRequestToGuid(id, classGuid);
    }

    private void toggleCategory(int id) {
        if (!selectedCategories.remove(id)) selectedCategories.add(id);
        update(feeds[0]);
        updateInterestsButton(true);
    }

    private int getListBottomPadding(int page) {
        int padding = navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS + (isInterestsButtonVisible() ? 60 : 0));
        return page == SEARCH ? Math.max(padding, imeHeight) : padding;
    }

    private boolean isInterestsButtonVisible() {
        return savingCategories || !selectedCategories.isEmpty() && !selectedCategories.equals(savedCategories);
    }

    private void updateInterestsButton(boolean animated) {
        boolean visible = isInterestsButtonVisible();
        if (saveInterestsPill != null) {
            if (saveInterestsPillVisible == null || saveInterestsPillVisible != visible) {
                saveInterestsPillVisible = visible;
                saveInterestsPill.animate().cancel();
                if (animated) {
                    if (visible) {
                        if (saveInterestsPill.getVisibility() != View.VISIBLE) {
                            saveInterestsPill.setAlpha(0f);
                            saveInterestsPill.setScaleX(.7f);
                            saveInterestsPill.setScaleY(.7f);
                            saveInterestsPill.setTranslationY(dp(10));
                        }
                        saveInterestsPill.setVisibility(View.VISIBLE);
                        saveInterestsPill.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0)
                            .setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(null).start();
                    } else {
                        saveInterestsPill.animate().alpha(0f).scaleX(.7f).scaleY(.7f).translationY(dp(10))
                            .setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                            .withEndAction(() -> saveInterestsPill.setVisibility(View.GONE)).start();
                    }
                } else {
                    saveInterestsPill.setAlpha(visible ? 1f : 0f);
                    saveInterestsPill.setScaleX(visible ? 1f : .7f);
                    saveInterestsPill.setScaleY(visible ? 1f : .7f);
                    saveInterestsPill.setTranslationY(visible ? 0 : dp(10));
                    saveInterestsPill.setVisibility(visible ? View.VISIBLE : View.GONE);
                }
            }
            saveInterestsPill.setEnabled(!savingCategories);
            saveInterestsButton.setLoading(savingCategories);
            saveInterestsButton.setCount(selectedCategories.size(), animated);
            saveInterestsPill.setContentDescription(getString(R.string.NewsSaveInterests) + ", " + selectedCategories.size());
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) saveInterestsPill.getLayoutParams();
            params.bottomMargin = navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
            saveInterestsPill.setLayoutParams(params);
        }
        for (int i = 0; i < feeds.length; i++) {
            FeedState state = feeds[i];
            if (state.list == null) continue;
            int padding = getListBottomPadding(i);
            if (state.list.getPaddingBottom() == padding) continue;
            state.list.setPadding(0, state.list.getPaddingTop(), 0, padding);
            if (state.emptyView != null) state.emptyView.requestLayout();
        }
    }

    private void saveCategories() {
        if (!hasOfficialNewsAccess() || savingCategories || selectedCategories.isEmpty() || selectedCategories.equals(savedCategories)) return;
        savingCategories = true;
        updateInterestsButton(true);
        TL_feed.TL_feed_setInterestCategories req = new TL_feed.TL_feed_setInterestCategories();
        req.category_ids.addAll(selectedCategories);
        int id = getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (destroyed || !hasOfficialNewsAccess()) return;
            savingCategories = false;
            if (response instanceof TLRPC.TL_boolTrue) {
                savedCategories.clear();
                savedCategories.addAll(req.category_ids);
                categoriesSaved = true;
                for (int i = feeds[0].items.size() - 1; i >= 0; i--) {
                    if (feeds[0].items.get(i) instanceof TL_feed.TL_feedItemInterestCategories) feeds[0].items.remove(i);
                }
                update(feeds[0]);
                Bulletin saved = BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.NewsInterestsSaved)).setPillStyle(true);
                if (saved.getLayout() instanceof Bulletin.LottieLayout) {
                    int tint = getThemedColor(Theme.key_undo_infoColor);
                    float third = 1f / 3f;
                    ((Bulletin.LottieLayout) saved.getLayout()).imageView.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[] {
                        0, 0, 0, 0, Color.red(tint),
                        0, 0, 0, 0, Color.green(tint),
                        0, 0, 0, 0, Color.blue(tint),
                        third, third, third, 0, 0,
                    }));
                }
                saved.show();
            } else {
                BulletinFactory.of(this).createErrorBulletin(getString(R.string.NewsInterestsError)).show();
            }
            updateInterestsButton(true);
        }));
        getConnectionsManager().bindRequestToGuid(id, classGuid);
    }

    private void openMessage(int page, MessageObject message) {
        if (timed == null || !hasOfficialNewsAccess()) return;
        Bundle args = new Bundle();
        long dialogId = message.getDialogId();
        args.putLong(dialogId < 0 ? "chat_id" : "user_id", Math.abs(dialogId));
        args.putInt("message_id", message.getId());
        args.putBoolean("from_news", true);
        args.putBoolean("for_news", true);
        if (getMessagesController().checkCanOpenChat(args, this)) {
            ChatActivity chatActivity = new ChatActivity(args);
            chatActivity.setNewsPreviewMessage(message);
            timed.end();
            prepareChat(page, message, chatActivity);
            presentFragment(chatActivity);
        }
    }

    private void prepareChat(int page, MessageObject message, ChatActivity chat) {
        FeedTelemetry.Event event = feedEvent(page, message, "open_post", null);
        if (event.attr != null) chat.feedVisit = FeedReports.newVisit(event.attr, new int[] {event.msgId}, message.messageOwner.grouped_id);
        chat.feedOpenPost = event;
    }

    private boolean sourceToolbarDrawnByHost;

    @Override public View getNewsSourceToolbar() { return simpleActionBar; }

    @Override public void setNewsSourceToolbarDrawnByHost(boolean enabled) {
        if (sourceToolbarDrawnByHost == enabled) return;
        sourceToolbarDrawnByHost = enabled;
        if (fragmentView != null) fragmentView.invalidate();
    }

    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        if (awaitingAccess) return true;
        if (isRowSwipeCandidate(forward)) return false;
        if (searchResultsVisible) return true;
        if (pager == null || pager.isManualScrolling()) return false;
        int[] location = new int[2];
        simpleActionBar.getLocationOnScreen(location);
        return event.getRawY() < location[1] + simpleActionBar.getHeight() || !pager.canScrollHorizontally(forward ? 1 : -1);
    }

    @Override public void onParentScrollToTop() {
        int page = searchResultsVisible ? SEARCH : pager != null ? pager.getCurrentPosition() : -1;
        if (page < 0 || feeds[page].list == null) return;
        FeedState state = feeds[page];
        if (state.list.layoutManager.findFirstVisibleItemPosition() < 2) {
            state.list.smoothScrollToPosition(0);
            return;
        }
        anchors[page] = null;
        if (state.scrollHelper == null) state.scrollHelper = new RecyclerAnimationScrollHelper(state.list, state.list.layoutManager);
        state.scrollHelper.setScrollDirection(RecyclerAnimationScrollHelper.SCROLL_DIRECTION_UP);
        state.scrollHelper.scrollToPosition(0, 0, false, true);
    }
    @Override public void onFragmentDestroy() {
        if (modeToggleIcon != null) {
            modeToggleIcon.release();
            modeToggleIcon = null;
        }
        accessNotice = null;
        newsModeHost = null;
        destroyed = true;
        AndroidUtilities.cancelRunOnUIThread(telemetryTick);
        if (timed != null && hasOfficialNewsAccess()) {
            timed.close();
            for (FeedReports.Reads r : reads) if (r != null) r.finish();
        }
        mode.cancel();
        for (MorphValue value : rowModes.values()) value.cancel();
        for (MorphValue value : showMore.values()) value.cancel();
        if (LaunchActivity.instance != null) {
            LaunchActivity.instance.getRootAnimatedInsetsListener().unsubscribeFromWindowInsetsAnimation(this);
        }
        if (searchRunnable != null) AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        getNotificationCenter().removeObserver(this, NotificationCenter.channelNewsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.didReceiveNewMessages);
        Bulletin.removeDelegate(this);
        super.onFragmentDestroy();
        for (FeedState state : feeds) {
            if (state.readRunnable != null) {
                AndroidUtilities.cancelRunOnUIThread(state.readRunnable);
                state.readRunnable.run();
            }
            state.setList(null);
            state.scrollHelper = null;
            state.refreshLayout = null;
            state.emptyView = null;
        }
    }

    private void showPostMenu(int page, FeedItemCell cell, MessageObject message, ArrayList<MessageObject> album) {
        if (isRowMorphing(page, message) || fragmentView == null) return;
        boolean recommended = page != 1;
        ArrayList<MessageObject> messages = album != null && !album.isEmpty() ? album : new ArrayList<>(Collections.singletonList(message));
        ItemOptions options = ItemOptions.makeOptions(this, cell);
        if (recommended) {
            options.add(R.drawable.msg_rate_up, getString(R.string.NewsInteresting), () -> sendFeedback(page, message, true));
            enlargeIcon(options);
            options.add(R.drawable.msg_rate_down, getString(R.string.NewsNotInterested), () -> sendFeedback(page, message, false));
            enlargeIcon(options);
            options.addGap();
        }
        boolean expand = !isRowExpanded(page, message);
        options.add(expand ? R.drawable.news_expanded : R.drawable.news_compact,
                getString(expand ? R.string.NewsExpandPost : R.string.NewsCollapsePost),
                () -> options.setOnScrimReturn(() -> setPostExpanded(page, cell, message, expand)));
        options.add(R.drawable.msg_link2, getString(R.string.CopyLink), () -> {
                copyLink(message);
                report(feedEvent(page, message, "forward", "copy_link"));
            })
            .add(R.drawable.msg_forward, getString(R.string.Forward), () -> forward(page, message, messages));
        int items = (recommended ? 2 : 0) + 3;
        int gaps = recommended ? 1 : 0;
        int menuHeight = dp(48) * items + dp(8) * gaps + dp(16);
        int[] location = new int[2];
        fragmentView.getLocationInWindow(location);
        int insetTop = location[1] + getHeaderHeight();
        int insetBottom = fragmentView.getRootView().getHeight() - location[1] - fragmentView.getHeight() + navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS);
        int available = fragmentView.getRootView().getHeight() - insetTop - insetBottom;
        int width = cell.getWidth(), height = cell.getHeight();
        if (width <= 0 || height <= 0 || available <= 0) return;
        int menuLimit = Math.max(dp(48), available - dp(32) - Math.min(dp(64), height));
        if (menuHeight > menuLimit) {
            options.setMaxHeight(menuLimit);
            menuHeight = menuLimit;
        }
        float scale = Math.min((width - dp(32)) / (float) width, (available - menuHeight - dp(32)) / (float) height);
        scale = Math.max(.05f, scale);
        float radius = dp(20) / scale;
        options.setScrimViewBackground(new CardBackground(getThemedColor(Theme.key_windowBackgroundWhite), radius))
            .setRoundRadius((int) radius)
            .setBlur(true)
            .allowMoveScrim()
            .setMoveScrimScale(scale)
            .setMoveScrimOpaque()
            .setMoveScrimInsets(insetTop, insetBottom)
            .forceBottom(true)
            .hideScrimUnder()
            .show();
    }

    private static class HeaderFade extends View implements ItemOptions.ScrimOverlay {
        HeaderFade(Context context) {
            super(context);
        }
    }

    private static class CardBackground extends android.graphics.drawable.Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rect = new RectF();
        private final float radius;
        private float progress;

        CardBackground(int color, float radius) {
            paint.setColor(color);
            this.radius = radius;
        }

        @Override public void draw(Canvas canvas) {
            rect.set(getBounds());
            canvas.drawRoundRect(rect, radius * progress, radius * progress, paint);
        }

        @Override public void setAlpha(int alpha) {
            progress = alpha / 255f;
        }

        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) {}

        @Override public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }
    }

    private static void enlargeIcon(ItemOptions options) {
        ActionBarMenuSubItem item = options.getLast();
        if (item == null || item.getImageView() == null) return;
        item.getImageView().setScaleX(1.25f);
        item.getImageView().setScaleY(1.25f);
    }

    private String postLink(MessageObject message) {
        TLRPC.Chat chat = getMessagesController().getChat(-message.getDialogId());
        String username = ChatObject.getPublicUsername(chat);
        String prefix = "https://" + getMessagesController().linkPrefix + "/";
        if (!TextUtils.isEmpty(username)) return prefix + username + "/" + message.getId();
        return prefix + "c/" + (-message.getDialogId()) + "/" + message.getId();
    }

    private void copyLink(MessageObject message) {
        AndroidUtilities.addToClipboard(postLink(message));
        BulletinFactory.of(this).createCopyLinkBulletin().show();
    }

    private void sendFeedback(int page, MessageObject message, boolean interesting) {
        report(feedEvent(page, message, interesting ? FeedTelemetry.Event.LIKE : FeedTelemetry.Event.DISLIKE, null));
        if (interesting) {
            BulletinFactory.of(this).createSimpleBulletin(getContext().getResources().getDrawable(R.drawable.msg_rate_up).mutate(), getString(R.string.NewsInterestingDone)).show();
            return;
        }
        FeedState state = feeds[page];
        AndroidUtilities.runOnUIThread(() -> {
            if (destroyed || !state.items.remove(message)) return;
            state.albums.remove(message);
            update(state);
        }, 420);
        BulletinFactory.of(this).createSimpleBulletin(getContext().getResources().getDrawable(R.drawable.msg_rate_down).mutate(), getString(R.string.NewsNotInterestedDone)).show();
    }

    private void forward(int page, MessageObject message, ArrayList<MessageObject> messages) {
        TLRPC.Chat chat = getMessagesController().getChat(-message.getDialogId());
        String link = TextUtils.isEmpty(ChatObject.getPublicUsername(chat)) ? null : postLink(message);
        ShareAlert alert = new ShareAlert(getParentActivity(), messages, null, ChatObject.isChannelAndNotMegaGroup(chat), link, false, resourceProvider);
        alert.setDelegate(new ShareAlert.ShareAlertDelegate() {
            @Override public boolean didCopy() {
                report(feedEvent(page, message, "forward", "copy_link"));
                return false;
            }
        });
        showDialog(alert);
    }

    private void openGallery(int page, FeedItemCell cell, int index) {
        ArrayList<MessageObject> media = new ArrayList<>(cell.getMedia());
        if (index >= media.size() || getParentActivity() == null) return;
        MessageObject item = media.get(index);
        String kind = FeedReports.mediaKind(item);
        MessageObject post = cell.getMessage();
        FeedTelemetry.Event event = kind != null ? feedEvent(page, post, "open_media", kind) : null;
        MessageObject first = media.get(0);
        PhotoViewer.getInstance().setParentActivity(this);
        boolean opened = PhotoViewer.getInstance().openPhoto(media, index, first.getDialogId(), 0, 0, new PhotoViewer.EmptyPhotoViewerProvider() {
            @Override
            public void willShowInChat(ChatActivity chat) {
                prepareChat(page, post, chat);
            }
            @Override
            public PhotoViewer.PlaceProviderObject getPlaceForPhoto(MessageObject messageObject, TLRPC.FileLocation fileLocation, int index, boolean needPreview, boolean closing) {
                if (messageObject == null) return null;
                for (FeedState state : feeds) {
                    UniversalRecyclerView list = state.list;
                    if (list == null || !list.isAttachedToWindow()) continue;
                    for (int i = 0; i < list.getChildCount(); i++) {
                        View child = list.getChildAt(i);
                        if (!(child instanceof FeedItemCell)) continue;
                        FeedItemCell feedCell = (FeedItemCell) child;
                        ArrayList<MessageObject> cellMedia = feedCell.getMedia();
                        for (int j = 0; j < cellMedia.size(); j++) {
                            MessageObject item = cellMedia.get(j);
                            if (item.getId() != messageObject.getId() || item.getDialogId() != messageObject.getDialogId()) continue;
                            BackupImageView image = feedCell.getGalleryImage(j);
                            if (image == null || !image.isAttachedToWindow() || image.getAlpha() <= 0f) return null;
                            int[] coords = new int[2];
                            image.getLocationInWindow(coords);
                            PhotoViewer.PlaceProviderObject object = new PhotoViewer.PlaceProviderObject();
                            object.viewX = coords[0];
                            object.viewY = coords[1];
                            object.parentView = list;
                            list.getLocationInWindow(coords);
                            object.animatingImageViewYOffset = -coords[1];
                            object.imageReceiver = image.getImageReceiver();
                            object.thumb = object.imageReceiver.getBitmapSafe();
                            object.radius = object.imageReceiver.getRoundRadius(true);
                            object.dialogId = messageObject.getDialogId();
                            object.clipTopAddition = getHeaderHeight();
                            return object;
                        }
                    }
                }
                return null;
            }
        });
        if (opened && event != null) beginTimed(event, true, null);
    }

    private void haptic() {
        try {
            if (fragmentView != null) fragmentView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        } catch (Exception ignore) {}
    }

    private void setExpandedMode(boolean expanded) {
        if (expandedMode == expanded) return;
        expandedMode = expanded;
        updateModeToggle(true);
        MessagesController.getGlobalMainSettings().edit().putBoolean(EXPANDED_KEY, expanded).apply();
        haptic();
        for (int page = 0; page < feeds.length; page++) anchors[page] = captureCentredAnchor(page);
        float target = expanded ? 1f : 0f;
        for (MorphValue row : rowModes.values()) row.animateTo(target);
        mode.animateTo(target);
    }

    private boolean setPostExpanded(int page, FeedItemCell cell, MessageObject expected, boolean expand) {
        FeedState state = feeds[page];
        MessageObject bound = cell.getMessage();
        if (destroyed || modeParked || isPaused() || !hasOfficialNewsAccess()
                || page != (searchResultsVisible ? SEARCH : pager == null ? -1 : pager.getCurrentPosition())
                || state.list == null || cell.getParent() != state.list
                || state.list.getChildAdapterPosition(cell) == RecyclerView.NO_POSITION
                || expected == null || bound == null || bound.currentAccount != currentAccount
                || bound.getDialogId() != expected.getDialogId() || bound.getId() != expected.getId()
                || isRowMorphing(page, bound) || isRowExpanded(page, bound) == expand) return false;
        toggleRow(page, cell);
        return true;
    }

    private void toggleRow(int page, FeedItemCell cell) {
        toggleRow(page, cell, true);
    }

    private static boolean rowAnimationsEnabled() {
        return SharedConfig.animationsEnabled() && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? ValueAnimator.areAnimatorsEnabled() : AndroidUtilities.getAnimatorDurationScale() > 0);
    }

    private void toggleRow(int page, FeedItemCell cell, boolean giveHaptic) {
        MessageObject message = cell.getMessage();
        FeedState state = feeds[page];
        if (message == null || state.list == null || cell.getParent() != state.list) return;
        int position = state.list.getChildAdapterPosition(cell);
        if (position == RecyclerView.NO_POSITION) return;
        String key = postKey(page, message);
        MorphValue row = rowModes.get(key);
        if (row == null) rowModes.put(key, row = new MorphValue(mode.value, mode.target));
        Anchor anchor = new Anchor();
        anchor.position = position;
        anchor.top = cell.getTop();
        anchor.row = row;
        anchor.from = row.value;
        anchors[page] = anchor;
        if (giveHaptic) haptic();
        float target = row.target > .5f ? 0f : 1f;
        if (target == 1f) report(feedEvent(page, message, "expand", null));
        if (rowAnimationsEnabled()) row.animateTo(target);
        else row.snapTo(target);
    }

    private void revealMore(int page, MessageObject message) {
        String key = postKey(page, message);
        MorphValue value = showMore.get(key);
        if (value == null || value.target < 1f) report(feedEvent(page, message, "expand", null));
        if (value == null) showMore.put(key, value = new MorphValue(0f, 0f));
        value.animateTo(1f);
    }

    private static String postKey(int page, MessageObject message) {
        return page + "_" + message.getDialogId() + "_" + message.getId();
    }

    private float expandProgress(int page, MessageObject message) {
        MorphValue row = rowModes.get(postKey(page, message));
        return row != null ? row.value : mode.value;
    }

    private boolean isRowExpanded(int page, MessageObject message) {
        MorphValue row = rowModes.get(postKey(page, message));
        return (row != null ? row.target : mode.target) > .5f;
    }

    private boolean isRowMorphing(int page, MessageObject message) {
        MorphValue row = rowModes.get(postKey(page, message));
        return row != null ? row.isRunning() : mode.isRunning();
    }

    private Anchor captureCentredAnchor(int page) {
        UniversalRecyclerView list = feeds[page].list;
        if (list == null || list.getChildCount() == 0 || !list.canScrollVertically(-1)) return null;
        float centre = (list.getHeight() - list.getPaddingBottom()) / 2f;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child.getTop() > centre || child.getBottom() < centre) continue;
            int position = list.getChildAdapterPosition(child);
            if (position == RecyclerView.NO_POSITION) continue;
            Anchor anchor = new Anchor();
            anchor.position = position;
            anchor.centre = centre;
            anchor.midOffset = (child.getTop() + child.getBottom()) / 2f - centre;
            return anchor;
        }
        return null;
    }

    private void applyAnchor(int page) {
        Anchor anchor = anchors[page];
        UniversalRecyclerView list = feeds[page].list;
        if (anchor == null || list == null) return;
        View view = list.layoutManager.findViewByPosition(anchor.position);
        if (view == null) return;
        int top;
        if (anchor.row != null) {
            MorphValue row = anchor.row;
            float travelled = row.target == anchor.from ? 1f : Math.max(0f, Math.min(1f, (row.value - anchor.from) / (row.target - anchor.from)));
            top = Math.round(AndroidUtilities.lerp(anchor.top, Math.max(0, anchor.top), travelled));
        } else {
            int height = view instanceof FeedItemCell ? ((FeedItemCell) view).getMorphHeight() : view.getHeight();
            top = Math.round(anchor.centre + anchor.midOffset - height / 2f);
        }
        list.layoutManager.scrollToPositionWithOffset(anchor.position, top);
    }

    private void onMorphFrame() {
        for (int page = 0; page < feeds.length; page++) {
            UniversalRecyclerView list = feeds[page].list;
            if (list == null) continue;
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (child instanceof FeedItemCell) ((FeedItemCell) child).syncProgress();
            }
            applyAnchor(page);
        }
    }

    private void onMorphEnd() {
        if (destroyed) return;
        onMorphFrame();
        if (mode.isRunning()) return;
        boolean running = false;
        for (Iterator<MorphValue> it = rowModes.values().iterator(); it.hasNext(); ) {
            MorphValue row = it.next();
            if (row.isRunning()) running = true;
            else if (row.target == mode.target) it.remove();
        }
        for (MorphValue value : showMore.values()) running |= value.isRunning();
        if (!running) Arrays.fill(anchors, null);
    }

    private boolean isRowSwipeCandidate(boolean forward) {
        if (LocaleController.isRTL != forward) return false;
        UniversalRecyclerView list = searchResultsVisible ? feeds[SEARCH].list : pager != null ? feeds[pager.getCurrentPosition()].list : null;
        return list instanceof FeedList && ((FeedList) list).isSwipeCandidate();
    }


    private void telemetryTick() {
        if (timed == null || modeParked || isFinished || !hasOfficialNewsAccess()) return;
        MainTabsActivity tabs = null;
        if (getParentLayout() != null) for (BaseFragment f : getParentLayout().getFragmentStack()) if (f instanceof MainTabsActivity) tabs = (MainTabsActivity) f;
        boolean selected = tabs != null && tabs.getCurrentVisibleFragment() == this;
        boolean visible = FeedReports.isVisible(tabs) && !FeedReports.hasDialog(this), active = selected && visible;
        boolean viewer = PhotoViewer.hasInstance() && PhotoViewer.getInstance().isVisible();
        timed.tick(visible, active, viewer, FeedReports.top(this));
        if (!selected && wasSelected) timed.end();
        wasSelected = selected;
        boolean counting = false;
        for (int page = 0; page < reads.length; page++) {
            boolean on = active && FeedReports.isHalfOnScreen(feeds[page].list);
            counting |= on;
            updateReads(page);
            reads[page].tracker.setActive(on);
            reads[page].tracker.tick();
        }
        AndroidUtilities.runOnUIThread(telemetryTick, counting || active ? 100 : 400);
    }

    private void updateReads(int page) {
        if (reads[page] == null || destroyed || modeParked || !hasOfficialNewsAccess()) return;
        FeedState state = feeds[page];
        ArrayList<FeedTelemetry.Entry> entries = new ArrayList<>();
        UniversalRecyclerView list = state.list;
        for (int i = 0; list != null && i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (!(child instanceof FeedItemCell) || ((FeedItemCell) child).getMessage() == null || child.getAlpha() < .5f) continue;
            FeedItemCell cell = (FeedItemCell) child;
            MessageObject post = cell.getMessage();
            float top = list.getTranslationY() + child.getY();
            FeedTelemetry.Attribution rec = slate(state, post);
            FeedTelemetry.Entry entry = FeedTelemetry.inView(post.getDialogId(), postId(state, post), post.messageOwner.grouped_id, top, top + child.getHeight(),
                list.getPaddingTop(), list.getHeight() - Math.max(list.getPaddingBottom(), imeHeight), (rec != null ? rec : NO_SLATE).with(layout(page, cell)));
            if (entry != null) entries.add(entry);
        }
        reads[page].tracker.update(entries);
    }

    private String layout(int page, FeedItemCell cell) {
        MessageObject message = cell.getMessage();
        if (!isRowExpanded(page, message)) return "card";
        MorphValue more = showMore.get(postKey(page, message));
        return cell.canShowMore() && (more == null || more.target < 1f) ? "cut" : "whole";
    }

    private static final FeedTelemetry.Attribution NO_SLATE = new FeedTelemetry.Attribution(null, 0, null);

    private static FeedTelemetry.Attribution slate(FeedState state, MessageObject message) {
        return state.recs.get(readKey(message.messageOwner));
    }

    private static String readKey(TLRPC.Message message) {
        return MessageObject.getDialogId(message) + ":" + (message.grouped_id != 0 ? "g" + message.grouped_id : message.id);
    }

    private static void attribute(FeedState state, List<TLRPC.Message> item, FeedTelemetry.Attribution attribution) {
        if (attribution.id == null) return;
        for (TLRPC.Message m : item) if (m != null && m.peer_id != null && !state.recs.containsKey(readKey(m))) state.recs.put(readKey(m), attribution);
    }

    private static int postId(FeedState state, MessageObject message) {
        Integer id = state.postIds.get(readKey(message.messageOwner));
        return id != null ? id : message.getId();
    }

    private FeedTelemetry.Event feedEvent(int page, MessageObject message, String action, String kind) {
        TLRPC.Chat chat = getMessagesController().getChat(-message.getDialogId());
        return new FeedTelemetry.Event(message.getDialogId(), chat != null && !chat.min ? chat.access_hash : 0, postId(feeds[page], message), action, kind,
            surface(page), slate(feeds[page], message), FeedReports.now(currentAccount), Utilities.random.nextLong());
    }

    private static String surface(int page) {
        return page == SEARCH ? "search" : page == ADDED ? "added" : "feed";
    }

    private void report(FeedTelemetry.Event event) {
        if (timed == null || !hasOfficialNewsAccess()) return;
        timed.end();
        FeedReports.event(currentAccount, event);
    }

    private void beginTimed(FeedTelemetry.Event event, boolean media, String ivUrl) {
        if (timed == null || !hasOfficialNewsAccess()) return;
        timed.begin(event, media, PhotoViewer.hasInstance() && PhotoViewer.getInstance().isVisible());
        FeedReports.hold(currentAccount, event, ivUrl);
    }

    private static class Anchor {
        int position;
        float centre, midOffset;
        MorphValue row;
        int top;
        float from;
    }

    private final class MorphValue {
        float value, target;
        private SpringAnimation spring;

        MorphValue(float value, float target) {
            this.value = value;
            this.target = target;
        }

        boolean isRunning() {
            return spring != null && spring.isRunning();
        }

        void animateTo(float to) {
            target = to;
            if (spring == null) {
                spring = new SpringAnimation(new FloatValueHolder(value));
                spring.setSpring(new SpringForce(to).setStiffness(MORPH_STIFFNESS).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
                spring.setMinimumVisibleChange(1f / 1000f);
                spring.addUpdateListener((animation, v, velocity) -> {
                    value = v;
                    onMorphFrame();
                });
                spring.addEndListener((animation, canceled, v, velocity) -> {
                    if (spring != animation) return;
                    value = v;
                    onMorphEnd();
                });
            }
            if (!spring.isRunning()) {
                if (value == to) return;
                spring.setStartValue(value);
            }
            spring.animateToFinalPosition(to);
        }

        void snapTo(float to) {
            SpringAnimation previous = spring;
            spring = null;
            if (previous != null) previous.cancel();
            value = target = to;
            onMorphEnd();
        }

        void cancel() {
            if (spring != null) spring.cancel();
        }
    }

    private class FeedList extends UniversalRecyclerView implements FeedItemCell.Host {
        private final int page;
        private final int touchSlop;
        private final IdentityHashMap<FeedItemCell, ValueAnimator> swipeReturns = new IdentityHashMap<>();
        private final int[] windowOrigin = new int[2];
        private FeedItemCell swipeCell;
        private long swipeDialogId;
        private int swipeMessageId, swipePointer;
        private float swipeDownX, swipeDownY, swipeOffsetOrigin;
        private boolean swiping, swipeExpands, swipeHaptic;

        FeedList(Context context, int page, Utilities.Callback2<ArrayList<UItem>, UniversalAdapter> fillItems, Utilities.Callback5<UItem, View, Integer, Float, Float> onClick, Utilities.Callback5Return<UItem, View, Integer, Float, Float, Boolean> onLongClick) {
            super(context, currentAccount, classGuid, fillItems, onClick, onLongClick, resourceProvider);
            this.page = page;
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        }

        @Override public int getPostLayoutAction(MessageObject message) {
            if (isRowMorphing(page, message)) return 0;
            return isRowExpanded(page, message) ? R.string.NewsCollapsePost : R.string.NewsExpandPost;
        }

        @Override public boolean setPostExpanded(FeedItemCell cell, MessageObject expected, boolean expand) {
            return NewsActivity.this.setPostExpanded(page, cell, expected, expand);
        }

        @Override public float getExpandProgress(MessageObject message) {
            return expandProgress(page, message);
        }

        @Override public float getShowMoreProgress(MessageObject message) {
            MorphValue value = showMore.get(postKey(page, message));
            return value != null ? value.value : 0f;
        }

        @Override public boolean onLink(MessageObject message, ClickableSpan span) {
            boolean mention = span instanceof URLSpanUserMention;
            TLRPC.User user = mention ? getMessagesController().getUser(Utilities.parseLong(((URLSpanUserMention) span).getURL())) : null;
            if (mention && user == null) return true;
            String url = mention ? "@" : span instanceof URLSpan && !(span instanceof FormattedDateSpan) ? ((URLSpan) span).getURL() : null;
            String kind = FeedTelemetry.linkKind(url, url != null && Browser.isInternalUrl(url, null));
            boolean repeat = kind != null && timed.event != null && url.equals(timedLink) && SystemClock.uptimeMillis() - timed.start < 1000;
            if (kind != null && !repeat) {
                boolean iv = kind.equals("iv");
                beginTimed(feedEvent(page, message, iv ? "open_iv" : "open_link", iv ? null : kind), false,
                    iv ? Browser.withoutWebAuthTokens(Uri.parse(url)).toString() : null);
                timedLink = url;
            }
            if (!mention) return false;
            if (!repeat) getMessagesController().openChatOrProfileWith(user, null, NewsActivity.this, 0, false);
            return true;
        }

        private boolean capturing;

        @Override protected void captureChild(Canvas canvas, View child, long drawingTime) {
            capturing = true;
            super.captureChild(canvas, child, drawingTime);
            capturing = false;
        }

        @Override public boolean drawChild(Canvas canvas, View child, long drawingTime) {
            if (!capturing && child instanceof FeedItemCell && ((FeedItemCell) child).isScrimHidden()) return false;
            return super.drawChild(canvas, child, drawingTime);
        }

        @Override protected boolean canHighlightChildAt(View child, float x, float y) {
            return !(child instanceof FeedItemCell && ((FeedItemCell) child).isInGallery(x, y)) && super.canHighlightChildAt(child, x, y);
        }

        @Override public void onChildAttachedToWindow(View child) {
            super.onChildAttachedToWindow(child);
            if (child instanceof FeedItemCell) ((FeedItemCell) child).syncProgress();
        }

        boolean isSwipeCandidate() {
            return swipeCell != null || swiping;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            return handleSwipe(event) || super.onInterceptTouchEvent(event);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            boolean alreadyClaimed = swiping;
            if (event.getActionMasked() != MotionEvent.ACTION_DOWN && handleSwipe(event)) {
                if (!alreadyClaimed) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.onTouchEvent(cancel);
                    cancel.recycle();
                }
                return true;
            }
            return super.onTouchEvent(event);
        }

        @Override public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (disallowIntercept && !swiping) swipeCell = null;
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }

        private boolean inSwipeStartZone(MotionEvent event) {
            float fromStart = LocaleController.isRTL ? getWidth() - event.getX() : event.getX();
            if (fromStart < 0 || fromStart >= getWidth() * .35f) return false;
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
            if (insets == null) return true;
            androidx.core.graphics.Insets edges = insets.getInsets(WindowInsetsCompat.Type.systemGestures());
            if (edges.left == 0 && edges.right == 0) return true;
            View window = getRootView();
            window.getLocationOnScreen(windowOrigin);
            float windowX = event.getRawX() - windowOrigin[0];
            return windowX >= edges.left && windowX < window.getWidth() - edges.right;
        }

        private void observeSwipe(MotionEvent event) {
            endSwipe(false);
            swiping = false;
            if (event.getPointerCount() != 1 || getScrollState() != SCROLL_STATE_IDLE
                    || mode.isRunning() || !inSwipeStartZone(event)) return;
            View child = findChildViewUnder(event.getX(), event.getY());
            if (!(child instanceof FeedItemCell cell) || cell.getMessage() == null || cell.getMessage().currentAccount != currentAccount
                    || cell.isInGallery(event.getX() - cell.getX(), event.getY() - cell.getY())) return;
            swipeCell = cell;
            swipeDialogId = cell.getMessage().getDialogId();
            swipeMessageId = cell.getMessage().getId();
            swipePointer = event.getPointerId(0);
            swipeDownX = event.getX();
            swipeDownY = event.getY();
            swipeExpands = !isRowExpanded(page, cell.getMessage());
            swipeHaptic = false;
        }

        private boolean isBoundPost(FeedItemCell cell, long dialogId, int messageId) {
            MessageObject message = cell.getMessage();
            return cell.getParent() == this && message != null && message.currentAccount == currentAccount && message.getDialogId() == dialogId
                    && message.getId() == messageId && getChildAdapterPosition(cell) != RecyclerView.NO_POSITION;
        }

        private boolean handleSwipe(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                observeSwipe(event);
                return false;
            }
            boolean terminal = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
            boolean consumed = swiping;
            if (swipeCell == null || action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1
                    || event.getPointerId(0) != swipePointer || !isBoundPost(swipeCell, swipeDialogId, swipeMessageId)
                    || mode.isRunning()) {
                endSwipe(false);
                if (terminal) swiping = false;
                return consumed;
            }
            if (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP) return consumed;

            float dx = (event.getX() - swipeDownX) * (LocaleController.isRTL ? -1f : 1f);
            float dy = Math.abs(event.getY() - swipeDownY);
            if (!swiping) {
                if (Math.max(Math.abs(dx), dy) <= touchSlop) {
                    if (terminal) swipeCell = null;
                    return false;
                }
                if (dx <= touchSlop || dx <= dy * 1.5f) {
                    swipeCell = null;
                    return false;
                }
                ValueAnimator returning = swipeReturns.remove(swipeCell);
                swipeOffsetOrigin = 0f;
                if (returning != null) {
                    float visible = swipeCell.getSwipeOffset(), threshold = dp(FeedItemCell.SWIPE_THRESHOLD);
                    float raw = visible > threshold ? threshold + (visible - threshold) / .3f : visible;
                    swipeOffsetOrigin = raw - dx;
                    returning.cancel();
                }
                swiping = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                cancelClickRunnables(true);
            }
            float threshold = dp(FeedItemCell.SWIPE_THRESHOLD);
            float offset = Math.max(0f, swipeOffsetOrigin + dx);
            if (offset > threshold) offset = threshold + (offset - threshold) * .3f;
            swipeCell.setSwipe(offset, swipeExpands);
            boolean reached = dx >= threshold;
            if (reached && !swipeHaptic) {
                swipeHaptic = true;
                haptic();
            }
            if (terminal) {
                endSwipe(reached);
                swiping = false;
            }
            return true;
        }

        private void endSwipe(boolean commit) {
            FeedItemCell cell = swipeCell;
            swipeCell = null;
            if (cell == null || !swiping) return;
            if (!isBoundPost(cell, swipeDialogId, swipeMessageId)) {
                if (cell.getParent() == this) cell.setSwipe(0f, false);
                return;
            }
            boolean expands = swipeExpands;
            commit = commit && expands != isRowExpanded(page, cell.getMessage());
            if (commit) toggleRow(page, cell, false);
            float offset = cell.getSwipeOffset();
            if (offset <= 0f || !rowAnimationsEnabled() || !cell.isAttachedToWindow()) {
                cell.setSwipe(0f, expands);
                return;
            }
            long dialogId = swipeDialogId;
            int messageId = swipeMessageId;
            ValueAnimator returning = ValueAnimator.ofFloat(offset, 0f);
            swipeReturns.put(cell, returning);
            returning.addUpdateListener(animation -> {
                if (isBoundPost(cell, dialogId, messageId)) {
                    cell.setSwipe((float) animation.getAnimatedValue(), expands);
                } else {
                    if (cell.getParent() == this) cell.setSwipe(0f, false);
                    animation.cancel();
                }
            });
            returning.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (swipeReturns.get(cell) == animation) swipeReturns.remove(cell);
                }
            });
            returning.setDuration(commit ? 315 : 300);
            returning.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            returning.start();
        }

        private void resetSwipe(FeedItemCell cell) {
            if (cell == swipeCell) swipeCell = null;
            ValueAnimator returning = swipeReturns.remove(cell);
            if (returning != null) returning.cancel();
            cell.setSwipe(0f, false);
        }

        @Override public void onChildDetachedFromWindow(View child) {
            if (child instanceof FeedItemCell cell) resetSwipe(cell);
            super.onChildDetachedFromWindow(child);
        }

        @Override protected void onDetachedFromWindow() {
            if (swipeCell != null) resetSwipe(swipeCell);
            for (FeedItemCell cell : new ArrayList<>(swipeReturns.keySet())) resetSwipe(cell);
            swiping = false;
            super.onDetachedFromWindow();
        }
    }

    private FragmentSearchField createSearchField(Context context) {
        FragmentSearchField field = new FragmentSearchField(context, resourceProvider) {
            @Override public boolean dispatchTouchEvent(MotionEvent ev) {
                if (ev.getAction() == MotionEvent.ACTION_DOWN && getAlpha() < 0.25f) return false;
                return super.dispatchTouchEvent(ev);
            }
        };
        field.setPadding(dp(4), dp(4), dp(4), dp(4));
        field.useAccessibleSearchControls();
        field.setPivotX(0);
        field.setPivotY(0);
        field.editText.setHint(getString(R.string.Search));
        field.editText.setContentDescription(getString(R.string.Search));
        field.setupBlurredBackground(getBaseSimpleGlass().factory.create(field).setColorProvider(BlurredBackgroundProviderImpl.topPanel(resourceProvider)));
        field.setBlurredBackgroundVisibility(0f);
        field.editText.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) openSearch();
        });
        field.setCloseButtonOnClickListener(this::closeSearch);
        field.setCloseButtonHideDuration(80);
        field.editText.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (searching) search(s.toString().trim());
            }
        });
        return field;
    }

    private int getSearchFieldOpenTop() {
        int row = simpleActionBar != null && simpleActionBar.getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0;
        return row + (ActionBar.getCurrentActionBarHeight() - dp(DialogsActivity.SEARCH_FIELD_HEIGHT)) / 2;
    }

    private int getSearchFieldTop() {
        return getHeaderHeight() - dp(9);
    }

    private float searchFieldCollapse(int page) {
        int max = dp(DialogsActivity.SEARCH_FIELD_HEIGHT);
        if (page < 0 || page >= SEARCH) return 0;
        UniversalRecyclerView list = feeds[page].list;
        if (list == null || list.getChildCount() == 0) return 0;
        FeedState state = feeds[page];
        if (state.notificationInset == null && list.layoutManager.findFirstVisibleItemPosition() > 0) return max;
        View first = list.layoutManager.findViewByPosition(0);
        if (first == null) return max;
        int stockTop = state.stockNotificationTop;
        return Math.max(0, Math.min(max, (stockTop >= 0 ? stockTop : list.getPaddingTop()) - first.getTop()));
    }

    private void updateSearchField() {
        if (searchField == null || pager == null) return;
        if (awaitingAccess) {
            updateNewsNotificationInsets();
            return;
        }
        int current = pager.getCurrentPosition();
        float position = pager.getPositionAnimated();
        float offset = Math.abs(position - current);
        int next = position > current ? current + 1 : current - 1;
        float collapse = AndroidUtilities.lerp(searchFieldCollapse(current), searchFieldCollapse(next), offset);
        float height = dp(DialogsActivity.SEARCH_FIELD_HEIGHT);
        float top = getSearchFieldTop() - collapse;
        float rowTop = getSearchFieldOpenTop();
        searchField.setTranslationY(AndroidUtilities.lerp(top, rowTop, searchFieldOpen));
        pager.setTranslationY((rowTop - top) * searchFieldOpen);
        if (accessNotice != null) accessNotice.setTranslationY(pager.getTranslationY());
        float alpha = AndroidUtilities.lerp(1f - collapse / height, 1f, searchFieldOpen);
        searchField.setAlpha(alpha);
        searchField.setVisibility(alpha > 0 ? View.VISIBLE : View.INVISIBLE);
        searchField.setBlurredBackgroundVisibility(searchFieldOpen);
        searchField.setTranslationZ(searchFieldOpen > 0 ? dp(1) : 0);
        float header = 1f - searchFieldOpen;
        if (tabs != null) {
            tabs.setAlpha(header);
        }
        if (headerMenu != null) {
            headerMenu.setAlpha(header);
            headerMenu.setVisibility(header > 0 ? View.VISIBLE : View.INVISIBLE);
            simpleActionBar.setMenuPillAlpha(header);
        }
        updateNewsNotificationInsets();
    }

    private void animateSearchField(boolean open) {
        if (searchFieldAnimator != null) searchFieldAnimator.cancel();
        searchFieldAnimator = ValueAnimator.ofFloat(searchFieldOpen, open ? 1f : 0f);
        searchFieldAnimator.addUpdateListener(a -> {
            searchFieldOpen = (float) a.getAnimatedValue();
            updateSearchField();
        });
        searchFieldAnimator.setDuration(350);
        searchFieldAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        searchFieldAnimator.start();
    }

    private FilterTabsView createTabs(Context context) {
        FilterTabsView view = new FilterTabsView(context, resourceProvider) {
            @Override protected int getTabDisplayMode() {
                return app.nimarkogram.messenger.AppConfig.TAB_TYPE_TEXT;
            }

            @Override public void scrollToTab(Tab tab, int position) {
                if (pager != null) pager.scrollToPosition(position);
            }

            @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                final int barWidth = MeasureSpec.getSize(widthMeasureSpec);
                final int leading = simpleActionBar.getBackButtonDrawable() != null ? dp(58) : dp(6);
                final float menuWidth = Math.max(headerMenu.getTargetPillWidth(), headerMenu.getPillWidth());
                final int trailing = dp(12) + (int) Math.ceil(Math.max(dp(46), menuWidth));
                final boolean menuOnLeft = simpleActionBar.isBrowseMenuOnLeft();
                final int left = menuOnLeft ? trailing : leading;
                final int right = menuOnLeft ? leading : trailing;
                final int available = Math.max(0, barWidth - left - right);
                final int centered = Math.max(0, barWidth - 2 * Math.max(left, right));
                final int budget = Math.max(1, (centered - 2 * dp(23.5f - 12) - dp(48)) / 2);
                setPageLabelPixelLimit(budget);
                final int count = getTabsCount();
                int labels = 0;
                for (int i = 0; i < count; i++) labels += getTab(i).getWidth(false) + dp(24);
                final int natural = 2 * dp(23.5f - 12) + getPaddingLeft() + getPaddingRight() + labels;
                final int extra = count == 0 ? 0 : Math.min(Math.round(labels * .25f / count),
                        Math.max(0, centered - natural) / count);
                final int width = Math.min(available, natural + count * extra);
                setExtraTabWidth(extra);
                setResizeReferenceWidth(barWidth);
                final int nominalLeft = (barWidth - width) / 2;
                setTranslationX(Math.max(left, Math.min(nominalLeft, barWidth - right - width)) - nominalLeft);
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightMeasureSpec);
            }
            @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
                getParent().requestDisallowInterceptTouchEvent(true);
                return super.onInterceptTouchEvent(ev);
            }
        };
        view.setBlurredBackground(getBaseSimpleGlass().factory.create(view)
            .setColorProvider(BlurredBackgroundProviderImpl.topPanelTabs(resourceProvider))
            .setRadius(dp(18))
            .setPadding(dp(NEWS_TABS_GLASS_PADDING)));
        view.setPadding(0, dp(7), 0, dp(7));
        view.setDelegate(new FilterTabsView.FilterTabsViewDelegate() {
            @Override public void onPageSelected(FilterTabsView.Tab tab, boolean forward) {
                if (pager != null) pager.scrollToPosition(tab.id);
            }
            @Override public void onPageScrolled(float progress) {}
            @Override public void onSamePageSelected() {
                onParentScrollToTop();
            }
            @Override public int getTabCounter(int tabId) {
                return 0;
            }
            @Override public boolean didSelectTab(FilterTabsView.TabView tabView, boolean selected) {
                return false;
            }
            @Override public boolean isTabMenuVisible() {
                return false;
            }
            @Override public void onDeletePressed(int id) {}
            @Override public void onPageReorder(int fromId, int toId) {}
            @Override public boolean canPerformActions() {
                return !searching && pager != null && !pager.isPageTransitionRunning();
            }
        });
        view.setAccessiblePageControls();
        view.addTab(0, 0, getString(R.string.NewsForYou), false, false, false);
        view.addTab(1, 1, getString(R.string.Added), false, false, false);
        view.finishAddingTabs(false);
        view.selectTabWithId(0, 1f);
        return view;
    }

    private void syncTabs() {
        if (tabs == null || pager == null) return;
        final int current = pager.getCurrentPosition();
        final View page = pager.getViewPages()[0];
        final int target = pager.getNextPosition();
        if (page == null || page.getMeasuredWidth() == 0 || pager.getViewPages()[1] == null || target < 0) {
            tabs.selectTabWithId(current, 1f);
            return;
        }
        final float progress = Math.min(1f, Math.abs(page.getTranslationX()) / page.getMeasuredWidth());
        final int selected = tabs.getCurrentTabId();
        tabs.selectTabWithId(selected == current ? target : current, selected == current ? progress : 1f - progress);
    }
}
