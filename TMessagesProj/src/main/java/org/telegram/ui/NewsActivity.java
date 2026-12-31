/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import java.lang.ref.WeakReference;
import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.animation.ValueAnimator;
import android.os.Build;
import android.os.SystemClock;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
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
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.ViewTreeObserver;
import app.nimarkogram.messenger.feed.NativeFeedSources;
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

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import app.nimarkogram.messenger.notifications.InAppNotifications;
import app.nimarkogram.messenger.notifications.NotificationInlinePanel;
import app.nimarkogram.messenger.notifications.NotificationListGlassSource;
import app.nimarkogram.messenger.notifications.NotificationListInset;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FeedReports;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FeedTelemetry;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.browser.Browser;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;

import org.telegram.messenger.Utilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.ActionBarPopupWindow;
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
import org.telegram.ui.Cells.FeedPromptCell;
import org.telegram.ui.Cells.FeedPinchArt;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.FormattedDateSpan;
import org.telegram.ui.Components.URLSpanUserMention;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.TranslateAlert2;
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
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.RecyclerAnimationScrollHelper;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.RLottieImageView;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.inset.WindowAnimatedInsetsProvider;
import org.telegram.ui.Components.ViewPagerFixed;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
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

    int activeNewsGeneration() {
        return canUseOfficialNews() && !isPaused() ? newsWorkGeneration : -1;
    }

    private int newsWorkGeneration;
    private final ArrayDeque<Runnable> pendingFeedUpdates = new ArrayDeque<>();
    private final Runnable finishFeedNavigation = () -> {
        while (!pendingFeedUpdates.isEmpty() && !isFeedPresentationBusy()) {
            pendingFeedUpdates.removeFirst().run();
        }
        int page = prefetchPage();
        if (page == ADDED) {
            scheduleAddedHeadCheck();
            markVisibleRead();
        }
        prefetch(page);
        if (page == 0) translateVisible(page);
    };

    private boolean isFeedNavigationRunning() {
        return newsModeHost != null && (newsModeHost.isPageTransitionRunning() || newsModeHost.isNewsSourceTransitionRunningForNotifications())
                || pager != null && pager.isPageTransitionRunning();
    }

    private boolean isFeedPresentationBusy() {
        if (isFeedNavigationRunning() || isMorphRunning()) return true;
        int page = prefetchPage();
        if (page < 0 || page >= SEARCH) return false;
        FeedState state = feeds[page];
        return state.initialPagePresented && state.list != null && state.list.isAttachedToWindow()
                && state.list.isSelectedPage() && (state.list.getAlpha() < 1f || state.list.fastScrollAnimationRunning);
    }

    private void applyFeedUpdate(Runnable update) {
        if (pendingFeedUpdates.isEmpty() && !isFeedPresentationBusy()) {
            update.run();
        } else {
            pendingFeedUpdates.addLast(update);
            if (!isFeedPresentationBusy()) onFeedNavigationSettled();
        }
    }

    void onFeedNavigationSettled() {
        AndroidUtilities.cancelRunOnUIThread(finishFeedNavigation);
        AndroidUtilities.runOnUIThread(finishFeedNavigation);
    }

    private void cancelPendingFeedUpdates() {
        AndroidUtilities.cancelRunOnUIThread(scheduleSourceChoices);
        pendingFeedUpdates.clear();
        AndroidUtilities.cancelRunOnUIThread(finishFeedNavigation);
    }

    private boolean canUseOfficialNews() {
        return !destroyed && !modeParked && currentAccount == UserConfig.selectedAccount && isCurrentNewsSession();
    }

    private boolean isCurrentNewsSession() {
        return hasOfficialNewsAccess() && newsNotificationOwner != 0
                && newsNotificationOwner == getUserConfig().getClientUserId()
                && newsNotificationLogin == getUserConfig().loginTime
                && newsNotificationSession == InAppNotifications.session(currentAccount);
    }

    private GlassSourceColor saveInterestsBlurSource;
    private MainTabsActivity newsModeHost;
    private boolean modeParked, refreshAddedOnReturn, refreshForYouOnReturn;
    private TLGen_feed_FeedMessages_feedMessages pendingAddedHead;
    private final LinkedHashMap<String, TLRPC.Message> addedLivePosts = new LinkedHashMap<>();
    private boolean addedHeadCheckPosted;
    private final Runnable checkAddedHead = this::applyAddedHeadAtTop;
    private long newsNotificationOwner;
    private int newsNotificationLogin;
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
        if (value) trackForYouOnView(false);
        modeParked = value;
        newsWorkGeneration++;
        cancelPendingFeedUpdates();
        cancelFeedReads();
        AndroidUtilities.cancelRunOnUIThread(telemetryTick);
        if (value) {
            if (translator != null) translator.retain(Collections.emptySet());
            releaseInAppNotificationPanel();
            if (wasSelected && timed != null && hasOfficialNewsAccess()) timed.end();
            wasSelected = false;
            for (FeedState state : feeds) cancelPrefetches(state.list, false);
            for (FeedReports.Reads r : reads) if (r != null) r.tracker.setActive(false);
        } else if (!isFinished) {
            if (refreshForYouOnReturn && canUseOfficialNews()) dropUnseenTail();
            prefetch(prefetchPage());
            if (canUseOfficialNews() && pager != null) {
                int page = pager.getCurrentPosition();
                if (page == 0 || page == 1) {
                    maybeRefreshOnOpen(page);
                    if (categories.isEmpty()) loadCategories();
                }
            }
            refreshSourceChoices();
            if (refreshAddedOnReturn) {
                refreshAddedOnReturn = false;
                if (feeds[ADDED].loaded || pager != null && pager.getCurrentPosition() == ADDED) refreshAddedChannels();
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
            int label = getThemedColor(Theme.key_featuredStickers_buttonText);
            for (int i = 0; i < 2; i++) {
                FeedState state = feeds[i];
                if (state.newPostsText != null) state.newPostsText.setTextColor(label);
                if (state.newPostsArrow != null) state.newPostsArrow.setColorFilter(new PorterDuffColorFilter(label, PorterDuff.Mode.SRC_IN));
                if (state.newPostsContent != null) state.newPostsContent.setBackground(newPostsPillBackground());
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
    private static final int PAGE_SIZE = 30;
    private static final int FEED_CACHE_LIMIT = 300;
    private static final long FOR_YOU_NEW_POSTS_MS = 10L * 60L * 1000L, FOR_YOU_START_OVER_MS = 60L * 60L * 1000L;
    private static final String FOR_YOU_VIEWED_KEY = "news_for_you_viewed", FOR_YOU_POST_KEY = "news_for_you_post", FOR_YOU_OFFSET_KEY = "news_for_you_offset";
    private static final String FOR_YOU_OWNER_KEY = "news_for_you_owner";
    private long forYouViewedAt;
    private long lastForYouCheck;
    private boolean checkForYouAfterLoad;
    private boolean forYouOnView;
    private boolean translationAllowed;
    private static final long FEED_READ_TIMEOUT_MS = 30_000L;
    private static final int RETRY = -1;
    private static final int RETRY_CATEGORIES = -2;
    private static final int ADDED = 1, SEARCH = 2;
    private static final int MODE_TOGGLE = 1;
    private static final String EXPANDED_KEY = "news_expanded";
    private static final float MORPH_STIFFNESS = 460f;
    private final FeedState[] feeds = {new FeedState(), new FeedState(), new FeedState()};
    private final ArrayList<TLGen_feed_InterestCategory> categories = new ArrayList<>();
    private final HashSet<Integer> selectedCategories = new HashSet<>();
    private final HashSet<Integer> savedCategories = new HashSet<>();
    private boolean savingCategories, destroyed, categoriesError, categoriesSaved;
    private FeedRead categoriesRequest;
    private int lastFontSize = SharedConfig.fontSize;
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
    private int lastSelectedPage = -1;
    private int shownTab;
    private boolean restoringTab, tabChosen;

    private static class FeedState {
        final ArrayList<Object> items = new ArrayList<>();
        final HashSet<String> messageKeys = new HashSet<>();
        final IdentityHashMap<MessageObject, ArrayList<MessageObject>> albums = new IdentityHashMap<>();
        final HashMap<String, FeedTelemetry.Attribution> recs = new HashMap<>();
        final HashMap<String, Integer> postIds = new HashMap<>();
        int unseenHeadRows;
        FeedList list;
        boolean initialPagePresented;
        int stockNotificationTop = -1;
        int savePromptPosition = -1;
        NotificationListInset notificationInset;

        void setList(FeedList list) {
            if (notificationInset != null) notificationInset.release();
            notificationInset = null;
            stockNotificationTop = -1;
            this.list = list;
        }
        RecyclerAnimationScrollHelper scrollHelper;
        FeedRefreshLayout refreshLayout;
        FrameLayout newPostsPillContainer;
        ProfileActivity.Button2 newPostsPill;
        View newPostsContent;
        ImageView newPostsArrow;
        TextView newPostsText;
        Boolean newPostsPillVisible;
        View emptyView;
        FlickerLoadingView loadingView;
        int caughtUpMessage = Utilities.random.nextInt(3);
        boolean loading, loaded, endReached, error, refreshPending, refreshPendingToTop, refreshing, retryRefresh, retryToTop;
        boolean appendAwaitingScroll;
        boolean cacheLoading, cacheLoaded, wantsOpenRefresh;
        final HashMap<Long, Boolean> channelAccess = new HashMap<>();
        ItemOptions postMenu;
        MessageObject menuPost;
        FeedRead request, openRequest;
        final HashSet<String> seen = new HashSet<>();
        final HashSet<String> unseenPosts = new HashSet<>();
        int firstUnseenPost = -1;
        boolean askNew;
        TLGen_FeedPosition offset, readPosition;
        TLGen_FeedPosition countedReadPosition;
        int unreadPrefixEnd, unreadPrefixCount;
        Runnable readRunnable;
    }

    private int sourcesFoldingCard;
    private final HashSet<Integer> sourcesPicked = new HashSet<>(), sourcesPickedInitial = new HashSet<>();
    private int lastSaveKind = 1;
    private boolean sourcesPickedInit, sourcesPickedAll;
    private HashSet<Long> sourcesFrozenOut;

    private NewsTranslator translator;

    private NewsTranslator translator() {
        if (translator == null) translator = new NewsTranslator(currentAccount, this::onPostTranslated, this::canTranslateVisible);
        return translator;
    }
    private int translateStep;
    private boolean translateSkipEdited;
    private boolean translateFolding;
    private final HashSet<String> translateSkipPicked = new HashSet<>();

    @Override public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        newsNotificationOwner = getUserConfig().getClientUserId();
        newsNotificationLogin = getUserConfig().loginTime;
        newsNotificationSession = InAppNotifications.session(currentAccount);
        if (!hasOfficialNewsAccess()) {
            for (FeedState state : feeds) state.loaded = state.endReached = true;
            return true;
        }
        final android.content.SharedPreferences prefs = MessagesController.getMainSettings(currentAccount);
        if (prefs.getLong(FOR_YOU_OWNER_KEY, newsNotificationOwner) == newsNotificationOwner) {
            forYouViewedAt = prefs.getLong(FOR_YOU_VIEWED_KEY, 0);
        }
        translationAllowed = getMessagesController().newsTranslationAllowed();
        timed = FeedReports.timed(currentAccount);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.appConfigUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.channelNewsUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.didReceiveNewMessages);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.newsFeedRead);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.dialogFiltersUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.filterSettingsUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.feedChannelAccessChanged);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.channelRightsUpdated);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.chatInfoDidLoad);
        NotificationCenter.getGlobalInstance().addWeakObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
        loadArchiveForSources();
        shownTab = NewsSettings.isOpenAdded(currentAccount) ? 1 : 0;
        NewsSettings.load(currentAccount);
        for (int i = 0; i < reads.length; i++) reads[i] = new FeedReports.Reads(currentAccount, surface(i));
        AndroidUtilities.runOnUIThread(telemetryTick, 100);
        FeedReports.resume(currentAccount);
        return true;
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (destroyed || !isCurrentNewsSession()) return;
        if (id == NotificationCenter.nimarkoChatProtectionChanged) {
            if (args.length > 0 && args[0] instanceof Integer changed && (changed < 0 || changed == currentAccount)) {
                refreshChannelAccess();
            }
            return;
        }
        if (account != currentAccount) return;
        if (id == NotificationCenter.feedChannelAccessChanged || id == NotificationCenter.channelRightsUpdated
                || id == NotificationCenter.chatInfoDidLoad || id == NotificationCenter.dialogsNeedReload
                || id == NotificationCenter.dialogFiltersUpdated || id == NotificationCenter.channelNewsUpdated) refreshChannelAccess();
        if (id == NotificationCenter.dialogFiltersUpdated || id == NotificationCenter.dialogsNeedReload
                || id == NotificationCenter.filterSettingsUpdated) {
            if (feeds[ADDED].list != null && !NewsHints.isFoldersAnswered(currentAccount)) {
                AndroidUtilities.cancelRunOnUIThread(scheduleSourceChoices);
                AndroidUtilities.runOnUIThread(scheduleSourceChoices);
            }
        } else if (id == NotificationCenter.channelNewsUpdated) {
            if (modeParked) refreshAddedOnReturn = true;
            else {
                int generation = newsWorkGeneration;
                applyFeedUpdate(() -> {
                    if (generation == newsWorkGeneration) refreshAddedChannels();
                });
            }
        } else if (id == NotificationCenter.currentUserPremiumStatusChanged || id == NotificationCenter.appConfigUpdated) {
            final boolean allowed = getMessagesController().newsTranslationAllowed();
            if (id == NotificationCenter.appConfigUpdated && translationAllowed == allowed) return;
            translationAllowed = allowed;
            if (!allowed) {
                translateStep = 0;
                translateFolding = false;
                translateSkipEdited = false;
                translateSkipPicked.clear();
            }
            update(feeds[0]);
            updateInterestsButton(true);
            applyTranslationSetting();
        } else if (id == NotificationCenter.newsSettingsUpdated) {
            if (args.length > 0 && args[0] == NewsSettings.HIDDEN_CHANGED) {
                update(feeds[0]);
                update(feeds[SEARCH]);
                return;
            }
            if (args.length > 0 && args[0] == NewsSettings.INTERESTS_CHANGED) {
                TLGen_feed_InterestCategories_interestCategories latest = NewsSettings.getInterests(currentAccount);
                if (latest != null) displayCategories(latest);
                return;
            }
            if (translateStep == 1 && !translateSkipEdited && !translateFolding) {
                HashSet<String> saved = NewsSettings.getSkippedLanguages(currentAccount);
                translateSkipPicked.clear();
                translateSkipPicked.addAll(saved != null ? saved : NewsSettings.defaultSkippedLanguages(currentAccount));
                translateSkipPicked.remove(NewsTranslator.target(currentAccount));
            }
            update(feeds[0]);
            update(feeds[1]);
            applyTranslationSetting();
            restoreTab();
            updateInterestsButton(true);
        } else if (id == NotificationCenter.newsFeedRead) {
            if (args.length < 2 || !(args[1] instanceof NewsSettings.Owner sender) || !sender.current(currentAccount)) return;
            TLGen_Update_updateReadFeed update = (TLGen_Update_updateReadFeed) args[0];
            if (update.filter_id != 0 || update.max_position == null) return;
            FeedState state = feeds[1];
            if (!isNewer(update.max_position, state.readPosition)) return;
            state.readPosition = update.max_position;
            getMessagesStorage().updateNewsFeedRead(1, state.readPosition);
            updateNewPostsPill(1, true);
        }
        if (id == NotificationCenter.dialogsNeedReload) {
            if (NewsHints.isArchiveAnswered(currentAccount)) return;
            int count = NewsSettings.countArchivedChannels(currentAccount);
            if (count != archivedChannels) {
                archivedChannels = count;
                update(feeds[1]);
            }
            loadArchiveForSources();
        } else if (id == NotificationCenter.didReceiveNewMessages) {
            int generation = newsWorkGeneration;
            applyFeedUpdate(() -> {
                if (generation == newsWorkGeneration && canUseOfficialNews()) addLivePosts(args);
            });
        }
    }

    private boolean mayShowPost(int page, MessageObject row) {
        return currentAccount == UserConfig.selectedAccount && row != null && !row.deleted
                && row.currentAccount == currentAccount && isCurrentNewsSession()
                && (page == ADDED || !NewsSettings.isHidden(currentAccount, -row.getDialogId()))
                && NativeFeedSources.allowsNews(currentAccount, row.getDialogId(), page == ADDED);
    }

    private boolean isVisibleChannel(int page, long dialog) {
        if (!NativeFeedSources.allowsNews(currentAccount, dialog, page == ADDED)) return false;
        if (page != ADDED) return true;
        return sourcesFrozenOut != null ? !sourcesFrozenOut.contains(dialog)
                : !NewsSettings.isExcludedFromAdded(currentAccount, dialog);
    }

    private void refreshChannelAccess() {
        for (FeedState state : feeds) {
            FeedList list = state.list;
            if (list == null) continue;
            if (state.postMenu != null && !mayShowPost(list.page, state.menuPost)) {
                state.postMenu.leaveScrimInPlace().dismiss();
            }
            if (state.channelAccess.isEmpty()) continue;
            boolean changed = false;
            for (var entry : state.channelAccess.entrySet()) {
                if (entry.getValue() != isVisibleChannel(list.page, entry.getKey())) {
                    changed = true;
                    break;
                }
            }
            if (!changed) continue;
            cancelPrefetches(list, false);
            if (list.isComputingLayout()) {
                list.post(() -> {
                    if (!destroyed && state.list == list && isCurrentNewsSession()) refreshChannelAccess();
                });
            } else {
                if (list.getItemAnimator() != null) list.getItemAnimator().endAnimations();
                list.adapter.update(false);
                if (list.page == 0 && translateStep == 1) updateInterestsButton(true);
                list.invalidate();
            }
        }
    }

    private void refreshAddedChannels() {
        pendingAddedHead = null;
        addedLivePosts.clear();
        loadFeed(ADDED, true, false);
    }

    private void addLivePosts(Object[] args) {
        long dialogId = (Long) args[0];
        if ((Boolean) args[2] || (Integer) args[3] != 0 || dialogId >= 0) return;
        TLGen_Chat chat = getMessagesController().getChat(-dialogId);
        if (!ChatObject.isChannelAndNotMegaGroup(chat) || ChatObject.isNotInChat(chat)
                || !NativeFeedSources.allowsNews(currentAccount, dialogId, true)) return;
        FeedState state = feeds[1];
        if (!state.loaded && !state.loading) return;
        ArrayList<MessageObject> messages = (ArrayList<MessageObject>) args[1];
        boolean hadItems = !state.items.isEmpty();
        int sizeBefore = state.items.size();
        int added = 0;
        for (MessageObject messageObject : messages) {
            TLRPC.Message message = messageObject.messageOwner;
            if (!isAddedPost(message) || message.id <= 0 || message instanceof TLRPC.TL_messageService) continue;
            if (addMessage(state, message, addedInsertionIndex(state, message, 0))) {
                addedLivePosts.put(feedMessageKey(message), message);
                added++;
            }
        }
        if (added > 0) {
            int insertedRows = state.items.size() - sizeBefore;
            finishPrepend(ADDED, insertedRows, hadItems);
        }
    }

    @Override public void clearViews() {
        if (searchFieldAnimator != null) searchFieldAnimator.cancel();
        searchFieldAnimator = null;
        searchFieldOpen = 0f;
        searchField = null;
        sourcesFrozenOut = null;
        sourcesFoldingCard = NewsSettings.CARD_NONE;
        searching = searchResultsVisible = false;
        search("");
        super.clearViews();
    }

    @Override
    public View createView(Context context) {
        releaseInAppNotificationPanel();
        searching = searchResultsVisible = false;
        searchQuery = "";
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override public void onItemClick(int id) {
                if (id == MODE_TOGGLE) setExpandedMode(!expandedMode);
                else if (id == -1 && canUseOfficialNews()) openNewsSettings();
            }
        });
        SimpleActionBarMenu menu = simpleActionBar.createMenu();
        headerMenu = menu;
        modeToggle = menu.addItem(MODE_TOGGLE, expandedMode ? R.drawable.news_compact : R.drawable.news_expanded);
        updateModeToggle(false);
        if (!awaitingAccess) {
            simpleActionBar.setBackButtonImage(R.drawable.news_customize);
            simpleActionBar.setBackButtonContentDescription(getString(R.string.NewsSettings));
        }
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
                if (pager != this || fragmentView == null || destroyed) return;
                syncTabs();
                updateSearchField();
                int current = getCurrentPosition();
                prefetch(current);
                if (current != shownTab && (current == 0 || current == 1)) {
                    shownTab = current;
                    if (!restoringTab && canUseOfficialNews()) {
                        tabChosen = true;
                        NewsSettings.setSelectedTab(currentAccount, current == 1);
                    }
                }
                if (current != lastSelectedPage) {
                    if (lastSelectedPage >= 0) cancelPrefetches(feeds[lastSelectedPage].list, false);
                    lastSelectedPage = current;
                    maybeRefreshOnOpen(current);
                    updateNewPostsPill(current, true);
                    updateInterestsButton(true);
                }
            }
            @Override protected void onScrollEnd() {
                super.onScrollEnd();
                if (pager == this && fragmentView != null && !destroyed) onFeedNavigationSettled();
            }

            @Override public void onStartTracking() {
                super.onStartTracking();
                closeEmptySearch();
            }
            @Override protected boolean canScrollForward(MotionEvent e) {
                return newsModeHost != null && !isRowSwipeCandidate(true) && super.canScrollForward(e);
            }
            @Override protected boolean canScrollBackward(MotionEvent e) {
                return !isPinching() && !isRowSwipeCandidate(false) && super.canScrollBackward(e);
            }
            @Override public boolean canScrollHorizontally(int direction) {
                return newsModeHost != null && super.canScrollHorizontally(direction);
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
                if (state.refreshLayout != null) cancelVisibleRefresh(state);
                FeedList list = createFeedList(context, viewType);
                state.setList(list);
                state.scrollHelper = null;
                state.refreshLayout = createRefreshLayout(context, viewType, list);
                state.refreshLayout.setIndicatorGlass(getBaseSimpleGlass().factory, BlurredBackgroundProviderImpl.topPanelTabs(resourceProvider));
                createNewPostsPill(context, viewType);
                state.refreshLayout.addIdleOverlay(state.newPostsPillContainer, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 60, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
                updateNewPostsPillPosition(viewType);
                return state.refreshLayout;
            }
            @Override public void bindView(View view, int position, int viewType) {
                feeds[position].list.prepareFirstPage();
                if (!feeds[position].loaded) {
                    if (!feeds[position].cacheLoaded) loadFeedCache(position);
                    else loadFeed(position, false);
                }
                updateNewPostsPill(position, false);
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
        simpleActionBar.setButtonsGlassColorProvider(headerGlassColors(false));
        getBaseSimpleGlass().setCapture((canvas, position) -> {
            for (FeedState state : feeds) {
                UniversalRecyclerView list = state.list;
                if (list == null || !list.isAttachedToWindow() || list.getVisibility() != View.VISIBLE || list.getAlpha() <= 0f) continue;
                float alpha = list.getAlpha();
                if (state != feeds[SEARCH]) {
                    if (pager.getVisibility() != View.VISIBLE || pager.getAlpha() <= 0f) continue;
                    alpha *= pager.getAlpha();
                }
                Blur3Utils.captureRelativeParent(list, canvas, position, list, root, (int) (255 * Math.min(1f, alpha)));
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
        BlurredBackgroundDrawableViewFactory factory = whiteIslandFactory();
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
        saveInterestsPill.setOnClickListener(v -> {
            if (!canUseOfficialNews()) return;
            int kind = floatingSaveKind();
            if (kind == SAVE_FOLDERS) answerFolders();
            else if (kind == SAVE_LANGUAGES) answerTranslate(true);
            else if (kind == SAVE_INTERESTS) saveCategories();
        });
        root.addView(saveInterestsPill, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 60, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        saveInterestsPillVisible = null;
        updateInterestsButton(false);
        loadCategories();
        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override public int getBottomOffset(int tag) {
                return navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS + (isInterestsButtonVisible() ? 60 : 0));
            }
        });
        refreshNewsModeSelector();
        if (!awaitingAccess && pager.getCurrentPosition() != shownTab) {
            restoringTab = true;
            pager.setPosition(shownTab);
            restoringTab = false;
        }
        return root;
    }

    private void restoreTab() {
        int tab = NewsSettings.isOpenAdded(currentAccount) ? 1 : 0;
        if (tabChosen || wasSelected || tab == shownTab) return;
        shownTab = tab;
        if (pager == null || pager.getCurrentPosition() == tab) return;
        restoringTab = true;
        pager.setPosition(tab);
        restoringTab = false;
    }

    private FeedRefreshLayout createRefreshLayout(Context context, int page, FeedList list) {
        return new FeedRefreshLayout(context, list, resourceProvider, () -> {
            if (list != feeds[page].list || isPaused() || !canUseOfficialNews()) {
                if (list.getParent() instanceof FeedRefreshLayout source) source.setRefreshing(false);
                return;
            }
            if (page == 0) feeds[page].askNew = true;
            loadFeed(page, true);
            if (page == 0) loadCategories();
        }) {
            @Override public boolean onInterceptTouchEvent(MotionEvent event) {
                return !isFullPageLoading(page) && super.onInterceptTouchEvent(event);
            }
        };
    }

    private FeedList createFeedList(Context context, int page) {
        FeedState state = feeds[page];
        FeedList list = new FeedList(context, page, (items, adapter) -> {
            state.countedReadPosition = null;
            state.channelAccess.clear();
            state.savePromptPosition = -1;
            if (awaitingAccess && page != SEARCH || page == SEARCH && TextUtils.isEmpty(searchQuery)) return;
            boolean feedShown = hasMessageItems(state) && !isFullPageLoading(page);
            FeedPromptCell.Prompt sources = page == 1 && feedShown ? sourcesPrompt() : null;
            if (sources != null) {
                state.savePromptPosition = items.size();
                items.add(FeedPromptCell.Factory.of(sources));
            }
            FeedPromptCell.Prompt hint = feedShown && page != SEARCH ? pinchHintPrompt(page) : null;
            if (hint != null && pinchHintSlot < 0) pinchHintSlot = expandedMode ? 1 : 2;
            FeedPromptCell.Prompt translate = page == 0 && feedShown ? translatePrompt() : null;
            int shownPosts = 0;
            for (Object object : state.items) {
                if (object instanceof MessageObject) {
                    MessageObject message = (MessageObject) object;
                    if (!state.channelAccess.computeIfAbsent(message.getDialogId(),
                            dialog -> isVisibleChannel(page, dialog))) continue;
                    if (page != ADDED && NewsSettings.isHidden(currentAccount, -message.getDialogId())) continue;
                    if (hint != null && shownPosts == pinchHintSlot) {
                        items.add(FeedPromptCell.Factory.of(hint));
                        hint = null;
                    }
                    if (translate != null && shownPosts == 3) {
                        state.savePromptPosition = items.size();
                        items.add(FeedPromptCell.Factory.of(translate));
                        translate = null;
                    }
                    items.add(FeedItemCell.Factory.of(message, state.albums.get(message)));
                    shownPosts++;
                }
                else {
                    if (!categories.isEmpty()) items.add(FeedCategoriesCell.Factory.of(NewsSettings.orderInterests(categories), selectedCategories, this::toggleCategory));
                    else if (categoriesError) items.add(UItem.asButton(RETRY_CATEGORIES, getString(R.string.Retry)));
                }
            }
            if (isFullPageLoading(page)) {
                if (state.loadingView == null) {
                    state.loadingView = new FlickerLoadingView(context, resourceProvider);
                    state.loadingView.setViewType(FlickerLoadingView.FEED_ITEM);
                    state.loadingView.setIsSingleCell(false);
                }
                items.add(UItem.asFullscreenCustom(state.loadingView, 0, false));
            } else if ((page == SEARCH || !state.refreshing && state.cacheLoaded) && (state.loading || !state.loaded)) {
                items.add(UItem.asFlicker(-10, FlickerLoadingView.FEED_ITEM));
            } else if (state.error) {
                items.add(UItem.asButton(RETRY, getString(R.string.Retry)));
            } else if (page == 1 && feedShown && !state.loading && state.loaded && !hasPostRows(items)) {
                if (state.emptyView == null) state.emptyView = createEmptyFeedView(context, state.caughtUpMessage);
                items.add(UItem.asCustom(state.emptyView, LayoutHelper.WRAP_CONTENT));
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
            if (page == 0) {
                HashSet<String> present = new HashSet<>();
                for (UItem item : items) if (item.object instanceof MessageObject) present.add(NewsTranslator.key(((MessageObject) item.object).messageOwner));
                translator().retain(present);
                indexNewPosts(state, items);
            }
        }, (item, view, position, x, y) -> {
            if (state.list == null || view.getParent() != state.list) return;
            item = state.list.adapter.getItem(state.list.getChildAdapterPosition(view));
            if (item == null) return;
            if (item.object instanceof MessageObject) {
                MessageObject message = (MessageObject) item.object;
                if (!mayShowPost(page, message)) return;
                FeedItemCell cell = view instanceof FeedItemCell ? (FeedItemCell) view : null;
                int galleryIndex = cell != null ? cell.getGalleryIndexAt(x, y) : -1;
                if (galleryIndex >= 0) openGallery(page, cell, galleryIndex);
                else if (cell != null && cell.isCut() && isShowMoreOnScreen(cell)) revealMore(page, message);
                else openMessage(page, message);
            }
            else if (item.id == RETRY) loadFeed(page, state.retryRefresh, state.retryToTop);
            else if (item.id == RETRY_CATEGORIES) loadCategories();
        }, (item, view, position, x, y) -> {
            if (state.list == null || view.getParent() != state.list) return false;
            item = state.list.adapter.getItem(state.list.getChildAdapterPosition(view));
            if (item != null && item.object instanceof MessageObject && view instanceof FeedItemCell) {
                showPostMenu(page, (FeedItemCell) view, (MessageObject) item.object, (ArrayList<MessageObject>) item.object2);
            } else {
                return false;
            }
            if (view.getParent() instanceof FeedList) ((FeedList) view.getParent()).holdGesture();
            return true;
        });
        list.setClipToPadding(false);
        list.setPadding(0, getHeaderHeight(), 0, getListBottomPadding(page));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_DRAGGING) return;
                list.pinAddedTopUntilLayout = false;
                anchors[page] = null;
                if (page != SEARCH) closeEmptySearch();
                else if (getParentActivity() != null) AndroidUtilities.hideKeyboard(getParentActivity().getCurrentFocus());
            }
            @Override public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (page == 0 && list == feeds[0].list && list.isSelectedPage()) noteSeen();
                if (settingsHint != null) settingsHint.invalidate();
                if (page != SEARCH) {
                    updateSearchField();
                    updateNewPostsPill(page, true);
                }
                if (dy > 0) state.appendAwaitingScroll = false;
                if (dy >= 0 && !state.appendAwaitingScroll && !state.error
                        && list.layoutManager.findLastVisibleItemPosition() >= list.adapter.getItemCount() - 5) loadFeed(page, false);
                if (page == ADDED) {
                    scheduleAddedHeadCheck();
                    markVisibleRead();
                }
                if (isMorphRunning()) return;
                translateVisible(page);
                updateReads(page);
                prefetch(page);
            }
        });
        glassEngine.addScrolledView(list);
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
        updateNewPostsPill(0, true);
        updateNewPostsPill(1, true);
        updateInterestsButton(true);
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
                || newsNotificationLogin != getUserConfig().loginTime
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
        if (height == 0 && !destroyed && !modeParked && !isPaused() && prefetchPage() == ADDED) onFeedNavigationSettled();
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
        updateNewPostsPillPosition(0);
        updateNewPostsPillPosition(ADDED);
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
        int previousPage = prefetchPage();
        if (previousPage >= 0) cancelPrefetches(feeds[previousPage].list, false);
        searchResultsVisible = visible;
        UniversalRecyclerView results = feeds[SEARCH].list;
        animateVisible(pager, !visible, this::onFeedNavigationSettled);
        if (accessNotice != null) animateVisible(accessNotice, !visible, null);
        animateVisible(results, visible, null);
        if (visible) results.scrollToPosition(0);
        prefetch(prefetchPage());
        ValueAnimator glass = ValueAnimator.ofFloat(0f, 1f).setDuration(240);
        glass.addUpdateListener(a -> glassEngine.invalidate());
        glass.start();
    }

    private static void animateVisible(View view, boolean visible, Runnable onShown) {
        view.animate().cancel();
        if (visible) view.setVisibility(View.VISIBLE);
        view.animate().alpha(visible ? 1f : 0f).scaleX(1f).scaleY(1f)
                .setDuration(220).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                .withEndAction(visible ? onShown : () -> view.setVisibility(View.GONE)).start();
    }

    private void search(String query) {
        if (query.equals(searchQuery)) return;
        searchQuery = query;
        FeedState state = feeds[SEARCH];
        if (searchRunnable != null) AndroidUtilities.cancelRunOnUIThread(searchRunnable);
        searchRunnable = null;
        if (state.request != null) {
            state.request.cancel();
            clearFeedLoading(state);
        }
        state.items.clear();
        state.messageKeys.clear();
        state.albums.clear();
        state.recs.clear();
        cancelPrefetches(state.list, true);
        state.postIds.clear();
        state.emptyView = null;
        state.loaded = false;
        state.error = false;
        state.endReached = false;
        state.refreshPending = false;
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
        if (state.list == null) return;
        FeedList list = state.list;
        boolean firstPage = list.page != SEARCH && !state.initialPagePresented;
        boolean hadPrompt = state.savePromptPosition >= 0;
        list.adapter.update(!firstPage);
        if (hadPrompt != (state.savePromptPosition >= 0)) updateInterestsButton(true);
        if (firstPage) list.prepareFirstPage();
        if (list.page == 0 && canUseOfficialNews() && NewsTranslator.isActive(currentAccount)) {
            list.post(() -> translateVisible(list.page));
        }
    }

    private boolean isAtVisibleAddedTop() {
        FeedState state = feeds[ADDED];
        FeedList list = state.list;
        if (list == null || !state.initialPagePresented || searching || !canPrefetch(list)
                || list.getAlpha() < 1f || list.fastScrollAnimationRunning || list.isLayoutRequested()
                || list.hasPendingAdapterUpdates() || list.canScrollVertically(-1)) return false;
        View first = list.layoutManager.findViewByPosition(0);
        return first != null && list.getChildAdapterPosition(first) == 0
                && list.layoutManager.getDecoratedTop(first) == list.getPaddingTop()
                && findFirstVisibleAdapterPosition(ADDED, false) == 0 && list.hasVisiblePost();
    }

    private void applyAddedHeadAtTop() {
        addedHeadCheckPosted = false;
        if (pendingAddedHead != null && feeds[ADDED].openRequest == null && isAtVisibleAddedTop()) consumeAddedHead();
    }

    private void scheduleAddedHeadCheck() {
        if (pendingAddedHead == null || addedHeadCheckPosted) return;
        addedHeadCheckPosted = true;
        AndroidUtilities.runOnUIThread(checkAddedHead);
    }

    private void consumeAddedHead() {
        FeedState state = feeds[ADDED];
        if (pendingAddedHead == null || !canUseOfficialNews() || state.refreshing || state.refreshPending) return;
        if (state.openRequest != null) {
            state.openRequest.cancel();
            state.openRequest = null;
        }
        if (state.request != null) {
            state.request.cancel();
            clearFeedLoading(state);
        }
        applyFeedPage(ADDED, true, true, pendingAddedHead);
    }

    private void finishPrepend(int page, int inserted, boolean hadPosts) {
        FeedState state = feeds[page];
        FeedList list = state.list;
        UItem anchorItem = null;
        int position = RecyclerView.NO_POSITION, offset = 0;
        if (page == 0 && inserted > 0 && list != null && list.getChildCount() > 0
                && state.initialPagePresented && !list.hasPendingAdapterUpdates() && !list.canScrollVertically(-1)) {
            clearNewPosts(state);
            list.layoutManager.scrollToPositionWithOffset(0, 0);
        } else if (page == ADDED && inserted > 0 && (isAtVisibleAddedTop() || list != null && list.pinAddedTopUntilLayout)) {
            state.unseenHeadRows = 0;
            list.pinAddedTopUntilLayout = true;
            list.layoutManager.scrollToPositionWithOffset(0, 0);
        } else if (inserted > 0 && hadPosts && state.initialPagePresented && list != null) {
            View anchor = list.layoutManager.findViewByPosition(list.layoutManager.findFirstVisibleItemPosition());
            position = anchor == null ? RecyclerView.NO_POSITION : list.getChildAdapterPosition(anchor);
            if (position != RecyclerView.NO_POSITION) {
                anchorItem = list.adapter.getItem(position);
                offset = list.layoutManager.getDecoratedTop(anchor) - list.getPaddingTop();
                int limit = inserted + Math.min(position, state.unseenHeadRows);
                if (anchorItem != null && anchorItem.object instanceof MessageObject row) {
                    int rawPosition = addedRowIndex(state, row.messageOwner);
                    if (rawPosition >= 0) limit = Math.min(limit, rawPosition);
                }
                trimFeedToCacheLimit(state, Math.min(limit, state.items.size()));
            }
        }
        if (page == 0 && hadPosts && inserted > 0
                && (!state.initialPagePresented || list == null || anchorItem != null)) {
            for (int i = 0; i < Math.min(inserted, state.items.size()); i++) {
                if (state.items.get(i) instanceof MessageObject post) state.unseenPosts.add(readKey(post.messageOwner));
            }
            state.unseenHeadRows = state.unseenPosts.size();
        }
        int trimmed = state.initialPagePresented ? 0 : trimFeedToCacheLimit(state, state.items.size());
        if (page == ADDED && trimmed > 0 && state.items.get(state.items.size() - 1) instanceof MessageObject last) {
            ArrayList<MessageObject> album = state.albums.get(last);
            TLRPC.Message tail = album == null || album.isEmpty() ? last.messageOwner : album.get(0).messageOwner;
            TLGen_FeedPosition newOffset = new TLGen_FeedPosition();
            newOffset.peer = tail.peer_id;
            newOffset.date = tail.date;
            newOffset.id = tail.id;
            state.offset = newOffset;
            state.endReached = false;
        }
        saveFeedCache(page);
        update(state);
        if (page == 0 && inserted > 0 && !state.initialPagePresented) {
            restoreForYouPlace();
        }
        if (anchorItem != null) {
            for (int i = 0; i < list.adapter.getItemCount(); i++) {
                UItem item = list.adapter.getItem(i);
                if (item == null || !anchorItem.equals(item) && !(anchorItem.object instanceof MessageObject before
                        && item.object instanceof MessageObject after && before.messageOwner.grouped_id != 0
                        && before.getDialogId() == after.getDialogId()
                        && before.messageOwner.grouped_id == after.messageOwner.grouped_id)) continue;
                int shift = i - position;
                if (shift > 0) list.animateSearchAfterPrepend();
                if (shift != 0) list.layoutManager.scrollToPositionWithOffset(i, offset);
                if (page == ADDED) state.unseenHeadRows = Math.max(0, state.unseenHeadRows + shift);
                break;
            }
        }
        updateNewPostsPill(page, true);
    }

    private static final class FeedRead implements ConnectionsManager.RequestDelegateWithCancellation {
        private final int generation, guid;
        private final ConnectionsManager connections;
        private NewsActivity owner;
        private Utilities.Callback<TLObject> result;
        private Runnable pendingApply;
        private int requestId;
        private boolean received, finished;
        private final Runnable timeout = this::onTimeout;

        FeedRead(NewsActivity owner, Utilities.Callback<TLObject> result) {
            this.owner = owner;
            generation = owner.newsWorkGeneration;
            guid = owner.classGuid;
            connections = owner.getConnectionsManager();
            this.result = result;
        }

        void send(TLMethod<?> request) {
            AndroidUtilities.runOnUIThread(timeout, FEED_READ_TIMEOUT_MS);
            try {
                requestId = connections.sendRequest(request, this);
                connections.bindRequestToGuid(requestId, guid);
            } catch (RuntimeException e) {
                FileLog.e(e);
                timeout.run();
            }
        }

        private void onTimeout() {
            if (finished || received) return;
            receive(null);
            if (requestId != 0) connections.cancelRequest(requestId, true);
        }

        private void receive(TLObject response) {
            if (finished || received) return;
            received = true;
            AndroidUtilities.cancelRunOnUIThread(timeout);
            pendingApply = () -> {
                if (finished) return;
                final Utilities.Callback<TLObject> callback = generation == owner.newsWorkGeneration ? result : null;
                finish();
                if (callback != null) callback.run(response);
            };
            owner.applyFeedUpdate(pendingApply);
        }

        private void finish() {
            finished = true;
            pendingApply = null;
            result = null;
            owner = null;
        }

        @Override public void run(TLObject response, TLRPC.TL_error error) {
            AndroidUtilities.runOnUIThread(() -> receive(error == null ? response : null));
        }

        @Override public void onCancelled() {
            run(null, null);
        }

        void cancel() {
            if (finished) return;
            if (pendingApply != null) owner.pendingFeedUpdates.remove(pendingApply);
            finish();
            AndroidUtilities.cancelRunOnUIThread(timeout);
            if (!received && requestId != 0) connections.cancelRequest(requestId, true);
        }
    }

    private void clearFeedLoading(FeedState state) {
        if ((state.refreshing || state.refreshPending) && state.refreshLayout != null) {
            state.refreshLayout.setRefreshing(false);
        }
        state.loading = state.refreshing = state.refreshPending = state.refreshPendingToTop = false;
        state.request = null;
    }

    private void cancelVisibleRefresh(FeedState state) {
        if (!state.refreshing && !state.refreshPending) return;
        if (state.request != null) state.request.cancel();
        clearFeedLoading(state);
        if (state.askNew && hasMessageItems(state)) state.askNew = false;
        update(state);
    }

    private void cancelFeedReads() {
        checkForYouAfterLoad = false;
        pendingAddedHead = null;
        AndroidUtilities.cancelRunOnUIThread(checkAddedHead);
        addedHeadCheckPosted = false;
        for (FeedState state : feeds) {
            boolean wasLoading = state.loading;
            if (state.askNew && !state.error && hasMessageItems(state)) state.askNew = false;
            if (state.request != null) state.request.cancel();
            clearFeedLoading(state);
            if (state.openRequest != null) {
                state.openRequest.cancel();
                state.openRequest = null;
            }
            state.cacheLoading = false;
            if (wasLoading && !destroyed) update(state);
        }
        if (categoriesRequest != null) categoriesRequest.cancel();
        categoriesRequest = null;
    }

    private void loadFeed(int page, boolean refresh) {
        loadFeed(page, refresh, refresh);
    }

    private void loadFeed(int page, boolean refresh, boolean moveToTop) {
        FeedState state = feeds[page];
        if (!canUseOfficialNews()) return;
        if (refresh && state.openRequest != null) {
            state.openRequest.cancel();
            state.openRequest = null;
        }
        if (!refresh && page != SEARCH && !state.cacheLoaded) {
            loadFeedCache(page);
            return;
        }
        if (state.loading) {
            state.refreshPending |= refresh;
            state.refreshPendingToTop |= refresh && moveToTop;
            return;
        }
        if (!refresh && state.endReached) return;
        if (page == SEARCH && TextUtils.isEmpty(searchQuery)) return;
        if (page == SEARCH && !refresh && (searchRunnable != null || !state.loaded)) return;
        String query = searchQuery;
        state.refreshing = refresh;
        state.retryRefresh = refresh;
        state.retryToTop = moveToTop;
        if (refresh && page == 0) checkForYouAfterLoad = false;
        if (refresh && (page == 0 || page == ADDED)) updateNewPostsPill(page, true);
        if (refresh && !isPaused() && state.refreshLayout != null) state.refreshLayout.setRefreshing(true);
        state.loading = true;
        state.error = false;
        update(state);

        TLMethod<?> request;
        final boolean asksNew = page == 0 && state.askNew;
        if (page == 0 || page == SEARCH) {
            TLMethod_feed_getForYou req = new TLMethod_feed_getForYou();
            req.limit = PAGE_SIZE;
            if (page == SEARCH) req.query = query;
            req.refresh = asksNew;
            request = req;
        } else {
            TLMethod_feed_getFeed req = new TLMethod_feed_getFeed();
            req.limit = PAGE_SIZE;
            req.offset_position = refresh ? null : state.offset;
            request = req;
        }
        NewsSettings.Snapshot settingsRequest = NewsSettings.snapshot(currentAccount);
        state.request = new FeedRead(this, response -> {
            boolean pending = state.refreshPending;
            boolean pendingToTop = state.refreshPendingToTop || refresh && moveToTop;
            clearFeedLoading(state);
            if (!canUseOfficialNews()) return;
            if (response instanceof TLGen_feed_FeedMessages) NewsSettings.apply(currentAccount, NewsSettings.settingsOf((TLGen_feed_FeedMessages) response), settingsRequest);
            if (pending) {
                state.askNew |= asksNew;
                loadFeed(page, true, pendingToTop);
                return;
            }
            if (page == SEARCH && !query.equals(searchQuery)) {
                if (!TextUtils.isEmpty(searchQuery) && searchRunnable == null) loadFeed(page, true);
                else update(state);
                return;
            }

            if (page == 0) {
                state.askNew = asksNew && !(response instanceof TLGen_feed_ForYouFeed);
            }
            applyFeedPage(page, refresh, moveToTop, response);
            if (page == 0 && checkForYouAfterLoad) {
                checkForYouAfterLoad = false;
                if (!refresh && !state.error) loadForYouHead();
            }
        });
        state.request.send(request);
    }

    private static TLRPC.Message latestEdit(HashMap<String, TLRPC.Message> edits, TLRPC.Message message) {
        if (edits == null || !isAddedPost(message)) return message;
        TLRPC.Message previous = edits.get(feedMessageKey(message));
        return previous != null && previous.grouped_id == message.grouped_id && previous.edit_date > message.edit_date
                ? previous : message;
    }

    private void applyFeedPage(int page, boolean refresh, boolean moveToTop, TLObject response) {
        FeedState state = feeds[page];
        final boolean firstBatch = !state.loaded || state.items.isEmpty();
        state.loaded = true;
        HashMap<String, TLRPC.Message> edits = null;
        if (page == ADDED && refresh && moveToTop && pendingAddedHead != null && response instanceof TLGen_feed_FeedMessages_feedMessagesNotModified) {
            response = pendingAddedHead;
        }
        if (refresh && (response instanceof TLGen_feed_ForYouFeed || response instanceof TLGen_feed_FeedMessages_feedMessages)) {
            if (page != SEARCH) state.cacheLoaded = true;
            state.unseenHeadRows = 0;
            if (page == ADDED) pendingAddedHead = null;
            if (page != SEARCH && !state.items.isEmpty()) {
                edits = new HashMap<>();
                for (Object item : state.items) {
                    if (!(item instanceof MessageObject row) || row.messageOwner.grouped_id == 0) continue;
                    ArrayList<MessageObject> album = state.albums.get(row);
                    for (MessageObject part : album == null ? Collections.singletonList(row) : album) {
                        if (part.messageOwner.edit_date > 0) edits.put(feedMessageKey(part.messageOwner), part.messageOwner);
                    }
                }
            }
            clearFeed(state);
        }
        TLGen_FeedPosition previousOffset = state.offset;
        int count = 0, added = 0;
        if (response instanceof TLGen_feed_ForYouFeed) {
            TLGen_feed_ForYouFeed feed = (TLGen_feed_ForYouFeed) response;
            Long recommendation = (feed.flags & 1) != 0 ? feed.recommendation_id : null;
            cachePeers(feed.users, feed.chats);
            count = feed.items.size();
            int rank = 0;
            for (TLGen_FeedItem item : feed.items) {
                if (item instanceof TLGen_FeedItem_feedItemMessage) {
                    attribute(state, Collections.singletonList(((TLGen_FeedItem_feedItemMessage) item).message), new FeedTelemetry.Attribution(recommendation, ++rank, "preview"));
                    if (addMessage(state, latestEdit(edits, ((TLGen_FeedItem_feedItemMessage) item).message))) added++;
                } else if (item instanceof TLGen_FeedItem_feedItemMessageGroup) {
                    ArrayList<TLRPC.Message> group = ((TLGen_FeedItem_feedItemMessageGroup) item).messages;
                    if (group != null) attribute(state, group, new FeedTelemetry.Attribution(recommendation, ++rank, "preview"));
                    TLRPC.Message main = pickGroupMessage(group);
                    if (addMessage(state, latestEdit(edits, main))) added++;
                    if (group != null) for (TLRPC.Message message : group) if (message != main) addMessage(state, latestEdit(edits, message));
                } else if (item instanceof TLGen_FeedItem_feedItemInterestCategories && page == 0 && !categoriesSaved && !hasCategories(state)) {
                    state.items.add(item);
                }
            }
        } else if (response instanceof TLGen_feed_FeedMessages_feedMessages) {
            TLGen_feed_FeedMessages_feedMessages feed = (TLGen_feed_FeedMessages_feedMessages) response;
            cachePeers(feed.users, feed.chats);
            count = feed.messages.size();
            for (TLRPC.Message message : feed.messages) {
                if (!isAddedPost(message)) continue;
                message = latestEdit(edits, message);
                TLRPC.Message live = addedLivePosts.remove(feedMessageKey(message));
                if (refresh && live != null && live.grouped_id == message.grouped_id && live.edit_date > message.edit_date) message = live;
                int index = state.items.size();
                if (!refresh && !addedLivePosts.isEmpty()) {
                    while (index > 0 && state.items.get(index - 1) instanceof MessageObject row
                            && compareAddedDates(message, newestAddedPart(state, row)) > 0) index--;
                }
                if (addMessage(state, message, index)) added++;
                else replaceKnownEdit(state, message);
            }
            if (refresh) {
                for (TLRPC.Message live : addedLivePosts.values()) {
                    addMessage(state, live, addedInsertionIndex(state, live, 0));
                }
            }
            if (feed.read_max_position != null && isNewer(feed.read_max_position, state.readPosition)) state.readPosition = feed.read_max_position;
            if (feed.min_position != null) {
                state.offset = feed.min_position;
            } else {
                for (int i = feed.messages.size() - 1; i >= 0; i--) {
                    TLRPC.Message last = feed.messages.get(i);
                    if (!isAddedPost(last)) continue;
                    state.offset = new TLGen_FeedPosition();
                    state.offset.date = last.date;
                    state.offset.peer = last.peer_id;
                    state.offset.id = last.id;
                    break;
                }
            }
        }
        boolean notModified = response instanceof TLGen_feed_FeedMessages_feedMessagesNotModified;
        if (notModified && refresh && moveToTop) {
            clearNewPosts(state);
            if (page == ADDED) pendingAddedHead = null;
        }
        state.error = !notModified && !(response instanceof TLGen_feed_ForYouFeed || response instanceof TLGen_feed_FeedMessages_feedMessages);
        state.appendAwaitingScroll = notModified && !refresh;
        if (!state.error && !notModified) {
            state.endReached = page == SEARCH || (page == 0 ? count == 0 : count < PAGE_SIZE || added == 0);
            if (page == ADDED && !refresh && count >= PAGE_SIZE && added == 0 && state.offset != null
                    && !sameFeedPosition(state.offset, previousOffset)) {
                state.endReached = false;
                state.appendAwaitingScroll = true;
            }
            if (page == 0 || page == 1) {
                saveFeedCache(page);
            }
        }
        if (page == 0 && !state.error && (firstBatch || refresh)) {
            forYouViewedAt = System.currentTimeMillis();
            MessagesController.getMainSettings(currentAccount).edit()
                    .putLong(FOR_YOU_OWNER_KEY, newsNotificationOwner).putLong(FOR_YOU_VIEWED_KEY, forYouViewedAt)
                    .remove(FOR_YOU_POST_KEY).remove(FOR_YOU_OFFSET_KEY).apply();
        }
        update(state);
        if (refresh && moveToTop && !state.error && state.list != null) {
            if (page == ADDED) {
                state.list.pinAddedTopUntilLayout = true;
                state.list.layoutManager.scrollToPositionWithOffset(0, 0);
            } else state.list.scrollToPosition(0);
        }
        if (page == 1 && state.list != null) state.list.post(this::markVisibleRead);
        if (page == 0) {
            if (refresh && !savingCategories && !hasCategories(state)) {
                selectedCategories.clear();
                selectedCategories.addAll(savedCategories);
            }
            updateInterestsButton(true);
        }
        if (page == 0 || page == 1) updateNewPostsPill(page, true);
        if (refresh) cancelPrefetches(state.list, true);
        else if (added > 0 && state.list != null) state.list.invalidatePrefetchWindow();
        if (state.list != null) state.list.post(() -> {
            prefetch(page);
            translateVisible(page);
        });
    }

    @Override public void onPause() {
        trackForYouOnView(false);
        super.onPause();
        cancelForYouHead();
        cancelVisibleRefresh(feeds[0]);
        cancelVisibleRefresh(feeds[ADDED]);
        for (FeedState state : feeds) cancelPrefetches(state.list, false);
    }

    @Override public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        onFeedNavigationSettled();
        if (newsModeHost != null) newsModeHost.prepareAdjacentNewsSourceAfterDraw(this);
    }

    @Override public void onParentTabAppear() {
        prefetch(prefetchPage());
        if (!awaitingAccess && !searchResultsVisible && pager != null && pager.getCurrentPosition() == 1) {
            markVisibleRead();
        }
        checkFontSize();
        if (pager != null) {
            maybeRefreshOnOpen(pager.getCurrentPosition());
        }
    }

    @Override public void onResume() {
        super.onResume();
        if (isCurrentNewsSession()) refreshChannelAccess();
        onFeedNavigationSettled();
        prefetch(prefetchPage());
        if (parentLayout == null || !parentLayout.isInPreviewMode()) hidePreviewBlur();
        checkFontSize();
        if (pager != null && (wasSelected || !feeds[pager.getCurrentPosition()].loaded)) {
            maybeRefreshOnOpen(pager.getCurrentPosition());
        }
    }

    private void checkFontSize() {
        if (lastFontSize == SharedConfig.fontSize) return;
        lastFontSize = SharedConfig.fontSize;
        for (FeedState state : feeds) {
            if (state.list == null) continue;
            state.list.getRecycledViewPool().clear();
            for (int i = 0; i < state.list.getChildCount(); i++) {
                View child = state.list.getChildAt(i);
                if (child instanceof FeedItemCell) ((FeedItemCell) child).checkFontSize();
            }
        }
    }

    private void markVisibleRead() {
        FeedState state = feeds[ADDED];
        FeedList list = state.list;
        if (list == null || !canUseOfficialNews() || !list.isSelectedPage() || searchResultsVisible
                || !state.initialPagePresented || !list.isShown() || list.getAlpha() <= 0f
                || list.fastScrollAnimationRunning || isFeedNavigationRunning() || list.hasPendingAdapterUpdates()) return;
        if (isFinished || isInPreviewMode() || LaunchActivity.getLastFragmentIncludeMainTabs() != this) return;
        float alpha = list.prepareVisiblePosts();
        if (alpha <= 0f) return;
        TLRPC.Message max = null;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (!(child instanceof FeedItemCell cell) || !list.isVisiblePost(cell, alpha)) continue;
            int position = list.getChildAdapterPosition(cell);
            UItem item = position < 0 ? null : list.adapter.getItem(position);
            MessageObject row = cell.getMessage();
            if (item == null || item.object != row || !mayShowPost(ADDED, row)) continue;
            TLRPC.Message message = newestAddedPart(state, row);
            if (max == null || compareAddedDates(message, max) > 0) max = message;
        }
        if (max == null || !isNewer(max.date, max.peer_id, max.id, state.readPosition)) return;
        TLGen_FeedPosition position = new TLGen_FeedPosition();
        position.date = max.date;
        position.peer = max.peer_id;
        position.id = max.id;
        state.readPosition = position;
        getMessagesStorage().updateNewsFeedRead(1, state.readPosition);
        updateNewPostsPill(1, true);
        if (state.readRunnable != null) AndroidUtilities.cancelRunOnUIThread(state.readRunnable);
        AndroidUtilities.runOnUIThread(state.readRunnable = () -> {
            state.readRunnable = null;
            if (!isCurrentNewsSession()) return;
            TLMethod_feed_readFeed req = new TLMethod_feed_readFeed();
            req.max_position = state.readPosition;
            final int account = currentAccount;
            final var sender = NewsSettings.Owner.capture(account);
            getConnectionsManager().sendRequest(req, (response, error) -> {
                if (sender.current(account) && response instanceof TLGen_Updates updates) {
                    MessagesController.getInstance(account).processUpdates(updates, false);
                }
            });
        }, 500);
    }

    private boolean isNewer(TLGen_FeedPosition a, TLGen_FeedPosition b) {
        return isNewer(a.date, a.peer, a.id, b);
    }

    private boolean isNewer(int date, TLGen_Peer peer, int id, TLGen_FeedPosition b) {
        if (b == null || date != b.date) return b == null || date > b.date;
        long dialog = DialogObject.getPeerDialogId(peer), other = DialogObject.getPeerDialogId(b.peer);
        if (dialog == other) return id > b.id;
        FeedState state = feeds[ADDED];
        if (!state.messageKeys.contains(dialog + ":" + id) || !state.messageKeys.contains(other + ":" + b.id)) return false;
        int first = -1, second = -1;
        for (int i = 0; i < state.items.size(); i++) {
            if (!(state.items.get(i) instanceof MessageObject row)) continue;
            long rowDialog = row.getDialogId();
            if (rowDialog != dialog && rowDialog != other) continue;
            int target = rowDialog == dialog ? id : b.id;
            boolean found = row.getId() == target;
            ArrayList<MessageObject> album = state.albums.get(row);
            if (!found && album != null) {
                for (MessageObject part : album) {
                    if (part.getId() == target) {
                        found = true;
                        break;
                    }
                }
            }
            if (found) {
                if (rowDialog == dialog) first = i;
                else second = i;
                if (first >= 0 && second >= 0) return first < second;
            }
        }
        return false;
    }

    private static TLRPC.Message newestAddedPart(FeedState state, MessageObject row) {
        ArrayList<MessageObject> album = state.albums.get(row);
        return album == null ? row.messageOwner : album.get(album.size() - 1).messageOwner;
    }

    private static boolean sameFeedPosition(TLGen_FeedPosition a, TLGen_FeedPosition b) {
        return b != null && a.date == b.date && a.id == b.id
                && DialogObject.getPeerDialogId(a.peer) == DialogObject.getPeerDialogId(b.peer);
    }

    private static boolean isAddedPost(TLRPC.Message message) {
        return message != null && message.peer_id != null && !(message instanceof TLRPC.TL_messageEmpty);
    }

    private static String feedMessageKey(TLRPC.Message message) {
        return MessageObject.getDialogId(message) + ":" + message.id;
    }

    private static int compareAddedDates(TLRPC.Message a, TLRPC.Message b) {
        int date = Integer.compare(a.date, b.date);
        if (date != 0 || MessageObject.getDialogId(a) != MessageObject.getDialogId(b)) return date;
        return Integer.compare(a.id, b.id);
    }

    private static int addedRowIndex(FeedState state, TLRPC.Message message) {
        for (int i = 0; i < state.items.size(); i++) {
            if (!(state.items.get(i) instanceof MessageObject row)) continue;
            if (row.getDialogId() == MessageObject.getDialogId(message) && (row.getId() == message.id
                    || message.grouped_id != 0 && row.messageOwner.grouped_id == message.grouped_id)) return i;
        }
        return -1;
    }

    private static int addedInsertionIndex(FeedState state, TLRPC.Message message, int start) {
        int insertion = start;
        for (int i = start; i < state.items.size() && state.items.get(i) instanceof MessageObject row; i++) {
            TLRPC.Message part = newestAddedPart(state, row);
            if (part.date < message.date) break;
            if (compareAddedDates(part, message) > 0) insertion = i + 1;
        }
        return insertion;
    }

    private boolean addMessage(FeedState state, TLRPC.Message message) {
        return addMessage(state, message, -1);
    }

    private boolean addMessage(FeedState state, TLRPC.Message message, int index) {
        if (message == null || message instanceof TLRPC.TL_messageEmpty || message.peer_id == null) return false;
        String key = feedMessageKey(message);
        if (!state.messageKeys.add(key)) {
            return state == feeds[0] && replaceKnownEdit(state, message);
        }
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
            if (state == feeds[ADDED] && album.get(album.size() - 1) == messageObject) {
                int target = i;
                while (target > 0 && state.items.get(target - 1) instanceof MessageObject prior
                        && compareAddedDates(messageObject.messageOwner, newestAddedPart(state, prior)) > 0) {
                    target--;
                }
                if (target < i) state.items.add(target, state.items.remove(i));
            }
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
        for (Object item : state.items) if (item instanceof TLGen_FeedItem_feedItemInterestCategories) return true;
        return false;
    }

    private void cachePeers(ArrayList<TLGen_User> users, ArrayList<TLGen_Chat> chats) {
        getMessagesController().putUsers(users, false);
        getMessagesController().putChats(chats, false);
        getMessagesStorage().putUsersAndChats(users, chats, true, true);
    }

    private void loadCategories() {
        if (categoriesRequest != null || !canUseOfficialNews()) return;
        categoriesError = false;
        NewsSettings.InterestRead read = NewsSettings.readInterests(currentAccount);
        categoriesRequest = new FeedRead(this, response -> {
            categoriesRequest = null;
            if (!canUseOfficialNews()) return;
            if (!(response instanceof TLGen_feed_InterestCategories_interestCategories)) {
                categoriesError = true;
                update(feeds[0]);
                return;
            }
            TLGen_feed_InterestCategories_interestCategories result = NewsSettings.acceptInterests(currentAccount, read, (TLGen_feed_InterestCategories_interestCategories) response);
            if (result != null) displayCategories(result);
        });
        categoriesRequest.send(new TLMethod_feed_getInterestCategories());
    }

    private void displayCategories(TLGen_feed_InterestCategories_interestCategories result) {
        categoriesError = false;
        categories.clear();
        categories.addAll(result.categories);
        if (!savingCategories) {
            boolean untouched = selectedCategories.equals(savedCategories);
            HashSet<Integer> available = new HashSet<>();
            for (TLGen_feed_InterestCategory category : categories) available.add(category.id);
            savedCategories.clear();
            savedCategories.addAll(result.selected);
            savedCategories.retainAll(available);
            selectedCategories.retainAll(available);
            if (untouched || selectedCategories.isEmpty()) {
                selectedCategories.clear();
                selectedCategories.addAll(savedCategories);
            }
        }
        updateInterestsButton(false);
        update(feeds[0]);
    }

    private void toggleCategory(int id) {
        if (savingCategories || categories.stream().noneMatch(category -> category.id == id)) return;
        if (!savedCategories.isEmpty() && selectedCategories.size() == 1 && selectedCategories.contains(id)) return;
        if (!selectedCategories.remove(id)) selectedCategories.add(id);
        update(feeds[0]);
        updateInterestsButton(true);
    }

    private int getListBottomPadding(int page) {
        int padding = navigationBarHeight + dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS + (isInterestsButtonVisible() ? 60 : 0));
        return page == SEARCH ? Math.max(padding, imeHeight) : padding;
    }

    private static final int SAVE_NONE = 0, SAVE_INTERESTS = 1, SAVE_FOLDERS = 2, SAVE_LANGUAGES = 3;

    private int floatingSaveKind() {
        if (searching) return SAVE_NONE;
        int page = pager != null ? pager.getCurrentPosition() : 0;
        if (page == 0) {
            if (savingCategories || hasCategories(feeds[0]) && !categories.isEmpty() && !selectedCategories.isEmpty() && !selectedCategories.equals(savedCategories)) return SAVE_INTERESTS;
            if (translateStep == 1 && !translateFolding && feeds[0].savePromptPosition >= 0 && getMessagesController().newsTranslationAllowed()
                    && !NewsHints.isTranslateAnswered(currentAccount)) return SAVE_LANGUAGES;
        } else if (page == 1) {
            FeedState state = feeds[ADDED];
            if (sourcesFoldingCard == NewsSettings.CARD_NONE && sourcesPickedInit && state.savePromptPosition >= 0
                    && state.list != null && !sourcesPicked.equals(sourcesPickedInitial) && !NewsHints.isFoldersAnswered(currentAccount)) {
                UItem item = state.list.adapter.getItem(state.savePromptPosition);
                if (item != null && item.object instanceof FeedPromptCell.Prompt prompt && "folders".equals(prompt.stateKey)
                        && prompt.selected.size() == sourcesPicked.size()) return SAVE_FOLDERS;
            }
        }
        return SAVE_NONE;
    }

    private boolean isInterestsButtonVisible() {
        return floatingSaveKind() != SAVE_NONE;
    }

    private void updateInterestsButton(boolean animated) {
        boolean visible = isInterestsButtonVisible();
        if (saveInterestsPill != null) {
            boolean stateChanged = saveInterestsPillVisible == null || saveInterestsPillVisible != visible;
            if (stateChanged || !animated && saveInterestsPill.getVisibility() != (visible ? View.VISIBLE : View.GONE)) {
                saveInterestsPillVisible = visible;
                saveInterestsPill.animate().cancel();
                if (animated && stateChanged) {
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
            saveInterestsPill.setEnabled(visible && !savingCategories);
            saveInterestsButton.setLoading(savingCategories);
            int kind = floatingSaveKind();
            if (kind != SAVE_NONE) lastSaveKind = kind;
            int count = lastSaveKind == SAVE_FOLDERS ? sourcesPicked.size() : lastSaveKind == SAVE_LANGUAGES ? translateSkipPicked.size() : selectedCategories.size();
            String label = getString(lastSaveKind == SAVE_FOLDERS || lastSaveKind == SAVE_LANGUAGES ? R.string.NewsSourcesFoldersSave : R.string.NewsSaveInterests);
            saveInterestsButton.setText(label, animated);
            saveInterestsButton.setCount(count, animated);
            saveInterestsPill.setContentDescription(label + ", " + count);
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


    private int archivedChannels = -1;

    private void loadArchiveForSources() {
        if (destroyed || NewsHints.isArchiveAnswered(currentAccount)) return;
        MessagesController controller = getMessagesController();
        if (controller.isLoadingDialogs(1)) return;
        ArrayList<TLGen_Dialog> archived = controller.getDialogs(1);
        if (archived != null && archived.size() >= 1000) return;
        boolean fromCache = !controller.isDialogsEndReached(1);
        if (fromCache || !controller.isServerDialogsEndReached(1)) controller.loadDialogs(1, -1, 100, fromCache);
    }

    private final Runnable refreshSourceChoices = this::refreshSourceChoices;
    private final Runnable scheduleSourceChoices = () -> {
        if (canUseOfficialNews() && !pendingFeedUpdates.contains(refreshSourceChoices)) applyFeedUpdate(refreshSourceChoices);
    };

    private void refreshSourceChoices() {
        FeedState state = feeds[ADDED];
        if (!canUseOfficialNews() || state.list == null || !hasMessageItems(state) || NewsHints.isFoldersAnswered(currentAccount)
                || sourcesFoldingCard != NewsSettings.CARD_NONE) return;
        ArrayList<MessagesController.DialogFilter> available = sourcesFolders();
        boolean changed = false;
        if (sourcesPickedInit && NewsSettings.sourceFoldersReady(currentAccount)) {
            HashSet<Integer> offered = new HashSet<>();
            for (MessagesController.DialogFilter folder : available) offered.add(folder.id);
            changed = sourcesPicked.retainAll(offered) | sourcesPickedInitial.retainAll(offered);
        }
        UItem first = state.list.adapter.getItem(0);
        if (first != null && first.object instanceof FeedPromptCell.Prompt prompt && "folders".equals(prompt.stateKey)) {
            if (prompt.chips.size() != available.size()) changed = true;
            for (int i = 0; !changed && i < available.size(); i++) {
                MessagesController.DialogFilter folder = available.get(i);
                FeedPromptCell.ChipSpec chip = prompt.chips.get(i);
                changed = !chip.id.equals(String.valueOf(folder.id)) || !TextUtils.equals(chip.text, folder.name);
            }
        } else if (!available.isEmpty() && sourcesCard() == NewsSettings.CARD_FOLDERS) {
            changed = true;
        }
        if (changed) {
            update(state);
            updateInterestsButton(true);
        }
    }

    private int sourcesCard() {
        if (sourcesFoldingCard != NewsSettings.CARD_NONE) return sourcesFoldingCard;
        if (!NewsHints.isArchiveAnswered(currentAccount) && NewsSettings.countArchivedChannels(currentAccount) > 0) return NewsSettings.CARD_ARCHIVE;
        if (!NewsHints.isFoldersAnswered(currentAccount) && !NewsSettings.foldersWithChannels(currentAccount).isEmpty()) return NewsSettings.CARD_FOLDERS;
        return NewsSettings.CARD_NONE;
    }

    private FeedPromptCell.Prompt sourcesPrompt() {
        int card = sourcesCard();
        if (card == NewsSettings.CARD_NONE) return null;
        FeedPromptCell.Prompt prompt;
        if (card == NewsSettings.CARD_ARCHIVE) {
            prompt = new FeedPromptCell.Prompt("news_sources", "archive");
            int count = Math.max(1, NewsSettings.countArchivedChannels(currentAccount));
            prompt.title = LocaleController.formatPluralString("NewsSourcesArchive", count, count);
            prompt.buttons.add(new FeedPromptCell.ButtonSpec(getString(R.string.NewsSourcesYes), true, true, () -> answerArchive(true)));
            prompt.buttons.add(new FeedPromptCell.ButtonSpec(getString(R.string.NewsSourcesNo), false, true, () -> answerArchive(false)));
        } else {
            prompt = new FeedPromptCell.Prompt("news_sources", "folders");
            prompt.title = getString(R.string.NewsSourcesFolders);
            ArrayList<MessagesController.DialogFilter> folders = sourcesFolders();
            if (!sourcesPickedInit) {
                sourcesPickedInit = true;
                sourcesPickedAll = false;
                sourcesPicked.clear();
                if (NewsHints.isFoldersAnswered(currentAccount)) sourcesPicked.addAll(NewsSettings.getShownFolders(currentAccount));
                sourcesPickedInitial.clear();
                sourcesPickedInitial.addAll(sourcesPicked);
            }
            for (MessagesController.DialogFilter folder : folders) {
                prompt.chips.add(new FeedPromptCell.ChipSpec(String.valueOf(folder.id), folder.name, null));
                if (sourcesPicked.contains(folder.id)) prompt.selected.add(String.valueOf(folder.id));
            }
            prompt.onChip = id -> {
                int folderId = Utilities.parseInt(id);
                if (!canUseOfficialNews() || sourcesFoldingCard != NewsSettings.CARD_NONE
                        || NewsHints.isFoldersAnswered(currentAccount) || sourcesFolders().stream().noneMatch(folder -> folder.id == folderId)) return;
                if (!sourcesPicked.remove(folderId)) sourcesPicked.add(folderId);
                sourcesPickedAll = NewsSettings.sourceFoldersReady(currentAccount) && sourcesPicked.size() == prompt.chips.size();
                update(feeds[1]);
                updateInterestsButton(true);
            };
        }
        if (sourcesFoldingCard != NewsSettings.CARD_NONE) {
            prompt.folded = () -> {
                if (sourcesFoldingCard == NewsSettings.CARD_NONE) return;
                sourcesFoldingCard = NewsSettings.CARD_NONE;
                update(feeds[1]);
                applySourcesToAdded();
            };
        }
        return prompt;
    }

    private HashSet<Long> sourcesExcluded() {
        HashSet<Long> out = new HashSet<>(), seen = new HashSet<>();
        for (Object object : feeds[1].items) {
            if (!(object instanceof MessageObject)) continue;
            long dialogId = ((MessageObject) object).getDialogId();
            if (seen.add(dialogId) && NewsSettings.isExcludedFromAdded(currentAccount, dialogId)) out.add(dialogId);
        }
        return out;
    }

    private void freezeAddedSources() {
        if (sourcesFrozenOut == null) sourcesFrozenOut = sourcesExcluded();
    }

    private void applySourcesToAdded() {
        HashSet<Long> before = sourcesFrozenOut;
        if (before == null) return;
        if (before.equals(sourcesExcluded())) {
            sourcesFrozenOut = null;
            return;
        }
        FeedList list = feeds[ADDED].list;
        if (list == null || !list.isAttachedToWindow() || !list.isSelectedPage() || searchResultsVisible) {
            sourcesFrozenOut = null;
            update(feeds[ADDED]);
        } else list.fadeSources(false);
    }

    private ArrayList<MessagesController.DialogFilter> sourcesFolders() {
        return NewsSettings.foldersWithChannels(currentAccount);
    }

    private void foldPrompt(int page) {
        FeedState state = feeds[page];
        FeedList list = state.list;
        if (list == null) return;
        UItem item = list.adapter.getItem(state.savePromptPosition);
        if (item == null || !(item.object instanceof FeedPromptCell.Prompt prompt) || prompt.folded == null) return;
        View child = list.layoutManager.findViewByPosition(state.savePromptPosition);
        if (child instanceof FeedPromptCell cell && cell.isAttachedToWindow()) cell.foldAway(prompt.folded);
        else prompt.folded.run();
    }

    private void answerArchive(boolean include) {
        if (!canUseOfficialNews()) return;
        if (sourcesFoldingCard != NewsSettings.CARD_NONE) return;
        freezeAddedSources();
        NewsSettings.setIncludesArchive(currentAccount, include);
        if (sourcesCard() != NewsSettings.CARD_FOLDERS) sourcesFoldingCard = NewsSettings.CARD_ARCHIVE;
        sourcesPickedInit = false;
        update(feeds[1]);
        if (sourcesFoldingCard != NewsSettings.CARD_NONE) foldPrompt(ADDED);
        else applySourcesToAdded();
        saveSources();
    }

    private void answerFolders() {
        if (!canUseOfficialNews()) return;
        if (sourcesFoldingCard != NewsSettings.CARD_NONE) return;
        HashSet<Integer> offered = new HashSet<>();
        for (MessagesController.DialogFilter folder : sourcesFolders()) offered.add(folder.id);
        if (!offered.containsAll(sourcesPicked)) return;
        freezeAddedSources();
        NewsSettings.setFolders(currentAccount, offered, sourcesPicked, sourcesPickedAll);
        sourcesFoldingCard = NewsSettings.CARD_FOLDERS;
        update(feeds[1]);
        foldPrompt(ADDED);
        updateInterestsButton(true);
        saveSources();
    }

    private void saveSources() {
        if (!canUseOfficialNews()) return;
        NewsSettings.saveSources(currentAccount, ok -> {
            if (!ok || !canUseOfficialNews()) return;
            onNewsSettingsSaved();
            loadFeed(1, true);
        });
    }


    private FeedPromptCell.Prompt translatePrompt() {
        if (NewsHints.isTranslateAnswered(currentAccount) && !translateFolding) return null;
        if (!translateFolding && !getMessagesController().newsTranslationAllowed()) return null;
        FeedPromptCell.Prompt prompt = new FeedPromptCell.Prompt("news_translate", translateStep == 0 ? "ask" : "languages");
        if (translateStep == 0) {
            String target = NewsTranslator.target(currentAccount);
            String language = org.telegram.ui.Components.TranslateAlert2.languageNameCapital(target);
            prompt.title = LocaleController.formatString(R.string.NewsTranslatePrompt, language == null ? target : language);
            prompt.buttons.add(new FeedPromptCell.ButtonSpec(getString(R.string.NewsTranslateYes), true, true, () -> {
                if (translateFolding || !getMessagesController().newsTranslationAllowed() || NewsHints.isTranslateAnswered(currentAccount)) return;
                translateStep = 1;
                translateSkipEdited = false;
                translateSkipPicked.clear();
                HashSet<String> saved = NewsSettings.getSkippedLanguages(currentAccount);
                translateSkipPicked.addAll(saved != null ? saved : NewsSettings.defaultSkippedLanguages(currentAccount));
                translateSkipPicked.remove(NewsTranslator.target(currentAccount));
                update(feeds[0]);
                updateInterestsButton(true);
            }));
            prompt.buttons.add(new FeedPromptCell.ButtonSpec(getString(R.string.NewsTranslateNotNow), false, true, () -> answerTranslate(false)));
        } else {
            prompt.title = getString(R.string.NewsTranslateSkip);
            addDontTranslateChips(prompt, currentAccount, translateSkipPicked);
            prompt.onChip = code -> {
                if (code.equals(NewsTranslator.target(currentAccount))) return;
                if (CHIP_MORE.equals(code)) {
                    NewsLanguageMenu.showMulti(this, FeedPromptCell.lastChip, NewsTranslator.target(currentAccount), translateSkipPicked, set -> {
                        translateSkipEdited = true;
                        translateSkipPicked.clear();
                        translateSkipPicked.addAll(set);
                        update(feeds[0]);
                        updateInterestsButton(true);
                    });
                    return;
                } else {
                    translateSkipEdited = true;
                    if (!translateSkipPicked.remove(code)) translateSkipPicked.add(code);
                }
                update(feeds[0]);
                updateInterestsButton(true);
            };
        }
        if (translateFolding) {
            prompt.folded = () -> {
                if (!translateFolding) return;
                translateFolding = false;
                translateStep = 0;
                update(feeds[0]);
            };
        }
        return prompt;
    }

    static String systemLanguage() {
        String lang = java.util.Locale.getDefault().getLanguage();
        return TextUtils.isEmpty(lang) ? "en" : lang.toLowerCase();
    }

    static ArrayList<String> translateLanguages(int account) {
        final String target = NewsTranslator.target(account);
        ArrayList<String> list = new ArrayList<>();
        for (org.telegram.messenger.TranslateController.Language l : org.telegram.messenger.TranslateController.getSuggestedLanguages(target)) {
            String code = NewsTranslator.normalize(l.code);
            if (!code.isEmpty() && !code.equals(target) && !list.contains(code)) list.add(code);
        }
        String system = systemLanguage();
        if (!system.equals(target) && !list.contains(system)) list.add(0, system);
        return list;
    }

    static final String CHIP_MORE = "more";

    static void addDontTranslateChips(FeedPromptCell.Prompt block, int account, java.util.Set<String> picked) {
        final String target = NewsTranslator.target(account);
        ArrayList<String> codes = new ArrayList<>();
        codes.add(target);
        for (String code : translateLanguages(account)) if (!codes.contains(code)) codes.add(code);
        for (String code : picked) if (!codes.contains(code)) codes.add(code);
        for (String code : codes) {
            String name = org.telegram.ui.Components.TranslateAlert2.languageNameCapital(code);
            block.chips.add(new FeedPromptCell.ChipSpec(code, name == null ? code : name, null));
            if (code.equals(target) || picked.contains(code)) block.selected.add(code);
        }
        block.chips.add(new FeedPromptCell.ChipSpec(CHIP_MORE, withIcon(getString(R.string.NewsTranslateMore), R.drawable.news_chevron_down), null));
    }

    private static CharSequence withIcon(String text, int icon) {
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(text + " \uFFFC");
        org.telegram.ui.Components.ColoredImageSpan span = new org.telegram.ui.Components.ColoredImageSpan(icon, org.telegram.ui.Components.ColoredImageSpan.ALIGN_CENTER);
        span.setSize(dp(12));
        sb.setSpan(span, sb.length() - 1, sb.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return sb;
    }

    private void answerTranslate(boolean translate) {
        if (!canUseOfficialNews()) return;
        if (translateFolding || !getMessagesController().newsTranslationAllowed() || NewsHints.isTranslateAnswered(currentAccount)) return;
        if (translate) {
            if (translateSkipEdited) NewsSettings.setSkippedLanguages(currentAccount, translateSkipPicked);
            NewsSettings.setTranslate(currentAccount, true, true);
        } else {
            NewsHints.setTranslateAnswered(currentAccount);
        }
        translateFolding = true;
        update(feeds[0]);
        foldPrompt(0);
        updateInterestsButton(true);
        if (translate) {
            NewsSettings.saveForYou(currentAccount, ok -> {
                if (ok && canUseOfficialNews()) onNewsSettingsSaved();
            });
        }
        applyTranslationSetting();
    }

    void applyTranslationSetting() {
        for (FeedState state : feeds) {
            if (state.list == null) continue;
            for (int i = 0; i < state.list.getChildCount(); i++) {
                View child = state.list.getChildAt(i);
                if (child instanceof FeedItemCell) ((FeedItemCell) child).updateTranslation(true);
            }
        }
        translateVisible(0);
    }

    private boolean canTranslateVisible() {
        FeedList list = feeds[0].list;
        return canUseOfficialNews() && list != null && list.adapter != null && list.isSelectedPage()
                && !searchResultsVisible && pager.getVisibility() == View.VISIBLE && !isFeedNavigationRunning();
    }

    private void translateVisible(int page) {
        if (page != 0 || !canTranslateVisible() || !NewsTranslator.isActive(currentAccount)) return;
        FeedState state = feeds[page];
        int first = state.list.layoutManager.findFirstVisibleItemPosition(), last = state.list.layoutManager.findLastVisibleItemPosition();
        if (first < 0) return;
        final int count = state.list.adapter.getItemCount();
        for (int position = first; position <= last && position < count; position++) {
            UItem item = state.list.adapter.getItem(position);
            if (item != null && item.object instanceof MessageObject row && mayShowPost(0, row)) translator().check(row.messageOwner);
        }
        for (int position = last + 1, ahead = 0; position < count && ahead < TRANSLATE_DETECT_AHEAD; position++) {
            UItem item = state.list.adapter.getItem(position);
            if (item == null || !(item.object instanceof MessageObject)) continue;
            if (mayShowPost(0, (MessageObject) item.object)) translator().detectAhead(((MessageObject) item.object).messageOwner);
            ahead++;
        }
    }

    private static final int TRANSLATE_DETECT_AHEAD = 12;

    private void onPostTranslated(TLRPC.Message message) {
        if (destroyed) return;
        UniversalRecyclerView list = feeds[0].list;
        if (list == null) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (child instanceof FeedItemCell cell && cell.getMessage() != null && cell.getMessage().messageOwner != null
                    && NewsTranslator.key(cell.getMessage().messageOwner).equals(NewsTranslator.key(message))) {
                cell.updateTranslation(true);
            }
        }
    }


    private boolean pinchHintFolding, pinchHintFoldingExpanded;
    private int pinchHintSlot = -1;

    private FeedPromptCell.Prompt pinchHintPrompt(int page) {
        if (NewsHints.isPinchHintDone(currentAccount) && !pinchHintFolding) return null;
        boolean expanded = pinchHintFolding ? pinchHintFoldingExpanded : mode.target > .5f;
        FeedPromptCell.Prompt prompt = new FeedPromptCell.Prompt("news_pinch", "hint");
        prompt.title = getString(expanded ? R.string.NewsPinchInHint : R.string.NewsPinchOutHint);
        prompt.artKey = "pinch";
        prompt.pinchOut = !expanded;
        prompt.art = context -> new FeedPinchArt(context, !expanded, resourceProvider);
        prompt.onClose = () -> finishPinchHint();
        if (pinchHintFolding) {
            prompt.folded = () -> {
                if (!pinchHintFolding) return;
                pinchHintFolding = false;
                update(feeds[0]);
                update(feeds[1]);
            };
        }
        return prompt;
    }

    private void finishPinchHint() {
        if (!canUseOfficialNews()) return;
        if (NewsHints.isPinchHintDone(currentAccount)) return;
        NewsHints.setPinchHintDone(currentAccount);
        pinchHintFolding = true;
        pinchHintFoldingExpanded = mode.target > .5f;
        update(feeds[0]);
        update(feeds[1]);
    }


    private String dontTranslateLanguage(int page, MessageObject message) {
        if (page != 0 || message == null || !NewsTranslator.isActive(currentAccount)) return null;
        if (translator().state(message.messageOwner) == NewsTranslator.STATE_NONE) return null;
        String lang = translator().sourceLanguage(message.messageOwner);
        if (lang == null || NewsTranslator.UNKNOWN.equals(lang) || TranslateAlert2.languageName(lang) == null) return null;
        return lang;
    }

    private static CharSequence dontTranslateText(String lang) {
        boolean[] accusative = new boolean[1];
        String name = TranslateAlert2.languageName(lang, accusative);
        return LocaleController.formatString(accusative[0] ? R.string.DoNotTranslateLanguage : R.string.DoNotTranslateLanguageOther, name);
    }

    private void dontTranslate(String lang) {
        if (!canUseOfficialNews() || !NewsTranslator.isActive(currentAccount)) return;
        HashSet<String> skip = NewsSettings.getSkippedLanguages(currentAccount);
        if (skip == null) skip = new HashSet<>();
        if (skip.add(lang)) {
            NewsSettings.setSkippedLanguages(currentAccount, skip);
            NewsSettings.saveForYou(currentAccount, null);
        }
        applyTranslationSetting();
        boolean[] accusative = new boolean[1];
        String name = TranslateAlert2.languageName(lang, accusative);
        CharSequence text = TranslateAlert2.capitalFirst(AndroidUtilities.replaceTags(LocaleController.formatString(accusative[0] ? R.string.AddedToDoNotTranslate : R.string.AddedToDoNotTranslateOther, name)));
        BulletinFactory.of(this).createSimpleBulletin(R.raw.msg_translate, text, getString(R.string.Settings), this::openNewsSettings).show();
    }


    void openNewsSettings() {
        if (!canUseOfficialNews()) return;
        NewsSettingsActivity settings = new NewsSettingsActivity(new NewsSettingsActivity.Delegate() {
            @Override
            public void onNewsSettingsChanged() {
                if (!canUseOfficialNews()) return;
                sourcesFrozenOut = null;
                update(feeds[0]);
                update(feeds[1]);
                applyTranslationSetting();
                updateInterestsButton(true);
            }

            @Override
            public void onNewsSettingsSaved(boolean sources) {
                if (!canUseOfficialNews()) return;
                if (sources) loadFeed(1, true);
                AndroidUtilities.runOnUIThread(NewsActivity.this::showSettingsSavedHint, 150);
            }
        });
        settings.setCurrentAccount(currentAccount);
        presentFragment(settings);
    }

    private void onNewsSettingsSaved() {
        AndroidUtilities.runOnUIThread(this::showSettingsSavedHint, 420);
    }

    private org.telegram.ui.Stories.recorder.HintView2 settingsHint;

    private void showSettingsSavedHint() {
        if (destroyed || !(fragmentView instanceof FrameLayout) || simpleActionBar == null) return;
        View gear = simpleActionBar.getBackButton();
        if (gear == null || gear.getVisibility() != View.VISIBLE || !gear.isAttachedToWindow()) return;
        if (settingsHint != null) settingsHint.hide();
        final org.telegram.ui.Stories.recorder.HintView2 hint = settingsHint = new org.telegram.ui.Stories.recorder.HintView2(getContext(), org.telegram.ui.Stories.recorder.HintView2.DIRECTION_TOP)
            .setMultilineText(true)
            .setDuration(3500)
            .setHideByTouch(true)
            .useScale(true)
            .setRounding(12)
            .setInnerPadding(11, 7.15f, 11, 6.85f)
            .setTextSize(14)
            .setLineHeight(16)
            .setArrowSize(7, 6)
            .setFrostedTail(2.5f, 4);
        hint.setPadding(Math.round(gear.getLeft() + simpleActionBar.getLeft()), 0, dp(8), 0);
        FeedState current = feeds[pager != null ? pager.getCurrentPosition() : 0];
        if (Build.VERSION.SDK_INT >= 31 && current.list != null) hint.setFrostedBackdrop(current.list);
        else hint.setGlass(getBaseSimpleGlass().factory);
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(getString(R.string.NewsSettingsSaved));
        text.setSpan(new org.telegram.ui.Components.TypefaceSpan(AndroidUtilities.bold()), 0, text.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.append('\n').append(getString(R.string.NewsSettingsSavedText));
        hint.setText(text);
        hint.setOnHiddenListener(() -> {
            AndroidUtilities.removeFromParent(hint);
            if (settingsHint == hint) settingsHint = null;
        });
        ((FrameLayout) fragmentView).addView(hint, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 150, Gravity.TOP | Gravity.FILL_HORIZONTAL));
        final int[] gearLoc = new int[2], rootLoc = new int[2];
        gear.getLocationInWindow(gearLoc);
        fragmentView.getLocationInWindow(rootLoc);
        final float gearCenterX = gearLoc[0] - rootLoc[0] + gear.getWidth() * gear.getScaleX() / 2f;
        final float gearBottom = gearLoc[1] - rootLoc[1] + gear.getHeight();
        hint.setJointPx(0, gearCenterX - hint.getPaddingLeft());
        hint.setTranslationY(gearBottom - AndroidUtilities.dpf2(1.67f) + dp(4));
        hint.show();
    }

    private void saveCategories() {
        if (!canUseOfficialNews() || savingCategories || selectedCategories.isEmpty() || selectedCategories.equals(savedCategories)) return;
        savingCategories = true;
        updateInterestsButton(true);
        TLMethod_feed_setInterestCategories req = new TLMethod_feed_setInterestCategories();
        req.category_ids.addAll(selectedCategories);
        int account = currentAccount;
        NewsSettings.Owner owner = NewsSettings.Owner.capture(account);
        long version = NewsSettings.beginInterests(account);
        int id = getConnectionsManager().sendRequest(req, NewsSettings.withCancellation((response, error) ->
                AndroidUtilities.runOnUIThread(() -> {
                    if (!owner.current(account)) return;
                    boolean current = NewsSettings.finishInterests(account, version, req.category_ids,
                            error == null && TLGen_Bool.boolTrue.is(response));
                    if (destroyed || currentAccount != account || !isCurrentNewsSession()) return;
                    if (current && (response != null || error != null)) {
                        finishSavingCategories(req, error == null ? response : null);
                    } else {
                        savingCategories = false;
                        updateInterestsButton(true);
                    }
                })));
        getConnectionsManager().bindRequestToGuid(id, classGuid);
    }

    private void finishSavingCategories(TLMethod_feed_setInterestCategories req, TLObject response) {
        if (destroyed || !isCurrentNewsSession()) return;
        savingCategories = false;
        if (TLGen_Bool.boolTrue.is(response)) {
            savedCategories.clear();
            savedCategories.addAll(req.category_ids);
            categoriesSaved = true;
            for (int i = feeds[0].items.size() - 1; i >= 0; i--) {
                if (feeds[0].items.get(i) instanceof TLGen_FeedItem_feedItemInterestCategories) feeds[0].items.remove(i);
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
    }

    private void openMessage(int page, MessageObject message) {
        if (!mayShowPost(page, message)) return;
        if (timed == null || !hasOfficialNewsAccess()) return;
        Bundle args = new Bundle();
        long dialogId = message.getDialogId();
        args.putLong(dialogId < 0 ? "chat_id" : "user_id", Math.abs(dialogId));
        args.putInt("message_id", message.getId());
        args.putBoolean("from_news", true);
        if (getMessagesController().checkCanOpenChat(args, this)) {
            carryTranslation(page, message);
            ChatActivity chatActivity = new ChatActivity(args);
            chatActivity.setNewsPreviewMessage(message);
            prepareNewsAlbum(chatActivity.getArguments(), message, feeds[page].albums.get(message));
            timed.end();
            prepareChat(page, message, chatActivity);
            presentFragment(chatActivity);
        }
    }

    private void carryTranslation(int page, MessageObject message) {
        if (page != 0 || message == null || translator().state(message.messageOwner) != NewsTranslator.STATE_TRANSLATED) return;
        final String from = translator().sourceLanguage(message.messageOwner);
        if (from == null || NewsTranslator.UNKNOWN.equals(from)) return;
        getMessagesController().getTranslateController().openedNewsTranslation(message, from, NewsTranslator.target(currentAccount));
    }

    private void prepareChat(int page, MessageObject message, ChatActivity chat) {
        if (page == ADDED && chat.getArguments().containsKey("news_album_group")) chat.getArguments().putBoolean("news_album_added", true);
        FeedTelemetry.Event event = feedEvent(page, message, "open_post", null);
        if (event.attr != null) chat.feedVisit = FeedReports.newVisit(event.attr, new int[] {event.msgId}, message.messageOwner.grouped_id);
        chat.feedOpenPost = event;
    }

    static void prepareNewsAlbum(Bundle args, MessageObject post, ArrayList<MessageObject> album) {
        if (post == null || post.messageOwner == null || post.deleted
                || post.getDialogId() >= 0 || args.getLong("chat_id") != -post.getDialogId()) return;
        final long groupId = post.messageOwner.grouped_id;
        final int target = args.getInt("message_id");
        if (groupId == 0 || target <= 0 || post.isDocument() || post.isMusic()) return;
        final java.util.List<MessageObject> members = album == null || album.isEmpty() ? Collections.singletonList(post) : album;
        final int[] ids = new int[members.size()];
        int count = 0;
        boolean found = false;
        for (MessageObject item : members) {
            if (item == null || item.messageOwner == null || item.deleted || item.getId() <= 0
                    || item.currentAccount != post.currentAccount || item.getDialogId() != post.getDialogId()
                    || item.messageOwner.grouped_id != groupId) continue;
            ids[count++] = item.getId();
            if (item.getId() == target) found = true;
        }
        if (!found) return;
        args.putBoolean("from_news", true);
        args.putLong("news_album_group", groupId);
        args.putIntArray("news_album_ids", count == ids.length ? ids : Arrays.copyOf(ids, count));
    }

    private boolean sourceToolbarDrawnByHost;

    @Override public View getNewsSourceToolbar() { return simpleActionBar; }

    @Override public void setNewsSourceToolbarDrawnByHost(boolean enabled) {
        if (sourceToolbarDrawnByHost == enabled) return;
        sourceToolbarDrawnByHost = enabled;
        if (!enabled && !modeParked && !destroyed) onFeedNavigationSettled();
        if (fragmentView != null) fragmentView.invalidate();
    }

    @Override public boolean canParentTabsSlide(MotionEvent event, boolean forward) {
        if (awaitingAccess) return true;
        if (isRowSwipeCandidate(forward)) return false;
        if (isPinching() || event.getPointerCount() > 1) return false;
        if (searchResultsVisible) return true;
        if (pager == null || simpleActionBar == null || pager.isManualScrolling()) return false;
        int[] location = new int[2];
        simpleActionBar.getLocationOnScreen(location);
        if (event.getRawY() < location[1] + simpleActionBar.getHeight()) return true;
        return newsModeHost != null ? !pager.canScrollHorizontally(forward ? 1 : -1)
                : forward || pager.getCurrentPosition() <= 0;
    }

    @Override public void onParentScrollToTop() {
        int page = searchResultsVisible ? SEARCH : pager != null ? pager.getCurrentPosition() : -1;
        if (page < 0 || feeds[page].list == null) return;
        if (page != SEARCH && (feeds[page].unseenHeadRows > 0 || page == ADDED && pendingAddedHead != null)) {
            onNewPostsPillClick(page);
            return;
        }
        scrollToTopOfPage(page);
    }

    private void scrollToTopOfPage(int page) {
        if (page < 0 || page >= feeds.length || feeds[page].list == null) return;
        FeedState state = feeds[page];
        if (state.list.layoutManager.findFirstVisibleItemPosition() < 2) {
            state.list.smoothScrollToPosition(0);
            return;
        }
        anchors[page] = null;
        if (state.scrollHelper == null) {
            state.scrollHelper = new RecyclerAnimationScrollHelper(state.list, state.list.layoutManager);
            FeedList scrollingList = state.list;
            state.scrollHelper.setScrollListener(() -> {
                scrollingList.scrollFrameReady = true;
                updateSearchField();
            });
            state.scrollHelper.setAnimationCallback(new RecyclerAnimationScrollHelper.AnimationCallback() {
                @Override public void onEndAnimation() {
                    scrollingList.scrollStartCollapse = -1f;
                    updateSearchField();
                    onFeedNavigationSettled();
                }
            });
        }
        state.scrollHelper.setScrollDirection(RecyclerAnimationScrollHelper.SCROLL_DIRECTION_UP);
        RecyclerView.ItemAnimator animator = state.list.getItemAnimator();
        state.scrollHelper.scrollToPosition(0, 0, false, true, animator != null && animator.isRunning());
    }

    private static final int PREFETCH_POSTS = 6;
    private static final long PREFETCH_TIMEOUT_MS = 30_000L;
    private final HashMap<String, Prefetch> prefetches = new HashMap<>();

    private final class Prefetch implements Runnable {
        final String name;
        final int position;
        final MessageObject message, part;
        final FeedItemCell.Preview preview;
        final boolean expanded;
        final FeedList list;
        ImageReceiver receiver;

        Prefetch(String name, FeedList list, int position, MessageObject message, MessageObject part,
                 FeedItemCell.Preview preview, boolean expanded) {
            this.name = name;
            this.list = list;
            this.position = position;
            this.message = message;
            this.part = part;
            this.preview = preview;
            this.expanded = expanded;
        }

        void start() {
            prefetches.put(name, this);
            receiver = new ImageReceiver();
            receiver.setCurrentAccount(part.currentAccount);
            receiver.setFileLoadingPriority(FileLoader.PRIORITY_LOW);
            receiver.setDelegate((image, set, thumb, memory) -> {
                if (set && !thumb) AndroidUtilities.runOnUIThread(this);
            });
            AndroidUtilities.runOnUIThread(this, PREFETCH_TIMEOUT_MS);
            receiver.setImage(preview.location, FeedItemCell.COMPACT_PREVIEW_FILTER, null, "jpg", part, 1);
        }

        @Override public void run() {
            if (prefetches.get(name) != this) return;
            prefetches.remove(name);
            release();
        }

        void release() {
            AndroidUtilities.cancelRunOnUIThread(this);
            receiver.setDelegate(null);
            receiver.clearImage();
        }
    }

    private int prefetchPage() {
        return searchResultsVisible ? SEARCH : pager != null ? pager.getCurrentPosition() : -1;
    }

    private boolean canPrefetch(FeedList list) {
        return list.page == prefetchPage() && feeds[list.page].list == list && !isPaused() && !isFinished && !isFeedNavigationRunning()
                && currentAccount == UserConfig.selectedAccount && canUseOfficialNews()
                && (newsModeHost == null || newsModeHost.getCurrentVisibleFragment() == this)
                && list.isAttachedToWindow() && list.getWindowVisibility() == View.VISIBLE && list.isShown();
    }

    private void prefetch(int page) {
        if (page < 0 || page >= feeds.length || page != prefetchPage()) return;
        FeedList list = feeds[page].list;
        if (list == null || feeds[page].messageKeys.isEmpty() || !list.isAttachedToWindow()
                || list.waitingForPrefetchDraw || list.checkingPrefetch) return;
        if (page != SEARCH && (!feeds[page].initialPagePresented || list.getAlpha() < 1f)) return;
        list.waitingForPrefetchDraw = true;
        list.getViewTreeObserver().addOnDrawListener(list.prefetchDraw);
        list.postDelayed(list.expirePrefetchDraw, 1000);
        list.postInvalidateOnAnimation();
    }

    private void collectPrefetch(FeedList list) {
        if (!canPrefetch(list) || feeds[list.page].messageKeys.isEmpty() || isMorphRunning()) {
            list.stopWaitingForPrefetchDraw();
            return;
        }
        int last = list.layoutManager.findLastVisibleItemPosition();
        if (last >= 0 && last == list.prefetchedFrom) {
            list.stopWaitingForPrefetchDraw();
            return;
        }
        if (last < 0 || list.hasPendingAdapterUpdates() || !list.hasVisiblePost()) {
            list.prefetchPosted = false;
            return;
        }
        list.stopWaitingForPrefetchDraw();
        list.prefetchedFrom = last;

        FeedState state = feeds[list.page];
        HashMap<String, Prefetch> candidates = new LinkedHashMap<>();
        int posts = 0;
        for (int i = last + 1; i < list.adapter.getItemCount() && posts < PREFETCH_POSTS; i++) {
            UItem item = list.adapter.getItem(i);
            if (item == null || !(item.object instanceof MessageObject message)) continue;
            if (!mayShowPost(list.page, message)) continue;
            posts++;
            ArrayList<MessageObject> album = state.albums.get(message);
            boolean expanded = expandProgress(list.page, message) > 0f;
            int pictures = 0;
            for (MessageObject part : album != null && !album.isEmpty() ? album : Collections.singletonList(message)) {
                if (pictures >= 3) break;
                FeedItemCell.Preview preview = FeedItemCell.preview(part, expanded);
                if (preview == null || preview.location == null) continue;
                pictures++;
                String name = FileLoader.getAttachFileName(preview.size, "jpg");
                if (!TextUtils.isEmpty(name) && !prefetches.containsKey(name) && !candidates.containsKey(name)) {
                    candidates.put(name, new Prefetch(name, list, i, message, part, preview, expanded));
                }
            }
        }
        if (candidates.isEmpty()) return;
        list.checkingPrefetch = true;
        int account = currentAccount, generation = newsWorkGeneration, revision = list.prefetchRevision;
        FileLoader loader = getFileLoader();
        long expires = SystemClock.elapsedRealtime() + PREFETCH_TIMEOUT_MS;
        boolean queued = Utilities.globalQueue.postRunnable(() -> {
            try {
                candidates.values().removeIf(p -> loader.getPathToAttach(p.preview.size, "jpg", true).exists());
            } catch (RuntimeException e) {
                FileLog.e(e);
                candidates.clear();
            }
            AndroidUtilities.runOnUIThread(() -> finishPrefetch(list, account, generation, revision, last,
                    expires, loader, candidates));
        });
        if (!queued) {
            list.checkingPrefetch = false;
            list.prefetchedFrom = -1;
        }
    }

    private void finishPrefetch(FeedList list, int account, int generation, int revision, int last,
                                long expires, FileLoader loader, HashMap<String, Prefetch> candidates) {
        list.checkingPrefetch = false;
        if (account != currentAccount || !canPrefetch(list) || !list.hasVisiblePost() || SystemClock.elapsedRealtime() >= expires) {
            list.prefetchedFrom = -1;
            return;
        }
        if (generation != newsWorkGeneration || revision != list.prefetchRevision || isMorphRunning()
                || list.hasPendingAdapterUpdates() || last != list.layoutManager.findLastVisibleItemPosition()) {
            list.prefetchedFrom = -1;
            prefetch(list.page);
            return;
        }
        for (Prefetch request : candidates.values()) {
            UItem item = list.adapter.getItem(request.position);
            if (item != null && item.object == request.message && request.part.currentAccount == account
                    && request.expanded == (expandProgress(list.page, request.message) > 0f)
                    && !prefetches.containsKey(request.name) && !loader.isLoadingFile(request.name)) {
                request.start();
            }
        }
    }

    private void cancelPrefetches(FeedList list, boolean removedPostsOnly) {
        if (list == null) return;
        if (!removedPostsOnly) list.stopWaitingForPrefetchDraw();
        list.invalidatePrefetchWindow();
        Iterator<Prefetch> it = prefetches.values().iterator();
        while (it.hasNext()) {
            Prefetch p = it.next();
            if (p.list != list || removedPostsOnly && indexOfIdentity(feeds[list.page].items, p.message) >= 0) continue;
            it.remove();
            p.release();
        }
    }

    private static int indexOfIdentity(ArrayList<Object> items, Object object) {
        for (int i = 0; i < items.size(); i++) if (items.get(i) == object) return i;
        return -1;
    }

    @Override public void onFragmentDestroy() {
        trackForYouOnView(false);
        cancelPendingFeedUpdates();
        for (FeedState state : feeds) {
            if (state.postMenu != null) state.postMenu.dismiss();
            if (state.list == null) continue;
            state.list.stopWaitingForPrefetchDraw();
            state.list.removeFirstPageListener();
            if (state.list.page != SEARCH) {
                state.list.animate().cancel();
                state.list.setAlpha(1f);
            }
        }
        for (Prefetch prefetch : prefetches.values()) prefetch.release();
        prefetches.clear();
        hidePreviewBlur();
        if (modeToggleIcon != null) {
            modeToggleIcon.release();
            modeToggleIcon = null;
        }
        accessNotice = null;
        newsModeHost = null;
        destroyed = true;
        if (translator != null) translator.close();
        cancelFeedReads();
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
        getNotificationCenter().removeObserver(this, NotificationCenter.appConfigUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.newsFeedRead);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogFiltersUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.filterSettingsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.feedChannelAccessChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.channelRightsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.chatInfoDidLoad);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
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
            state.newPostsPillContainer = null;
            state.newPostsPill = null;
            state.newPostsContent = null;
            state.newPostsArrow = null;
            state.newPostsText = null;
            state.newPostsPillVisible = null;
            state.emptyView = null;
            state.loadingView = null;
        }
    }

    private boolean isFullPageLoading(int page) {
        if (page == SEARCH && TextUtils.isEmpty(searchQuery)) return false;
        FeedState state = feeds[page];
        if (page != SEARCH && !state.cacheLoaded) return false;
        return state.items.isEmpty() && (page == SEARCH || !state.refreshing) && (state.loading || !state.loaded);
    }

    private void showPostMenu(int page, FeedItemCell cell, MessageObject message, ArrayList<MessageObject> album) {
        if (!mayShowPost(page, message)) return;
        if (isRowMorphing(page, message) || fragmentView == null) return;
        boolean recommended = page != 1;
        ArrayList<MessageObject> messages = album != null && !album.isEmpty() ? album : new ArrayList<>(Collections.singletonList(message));
        if (!isRowExpanded(page, message)) {
            showPostChatPreview(page, message, messages, recommended);
            return;
        }
        ItemOptions options = ItemOptions.makeOptions(this, cell);
        if (recommended) {
            options.addView(feedbackRow(22, () -> { options.dismiss(); sendFeedback(page, message, true); }, () -> { options.leaveScrimInPlace().dismiss(); sendFeedback(page, message, false); }));
            options.addGap();
        }
        boolean expand = !isRowExpanded(page, message);
        options.add(expand ? R.drawable.news_expanded : R.drawable.news_compact,
                getString(expand ? R.string.NewsExpandPost : R.string.NewsCollapsePost),
                () -> options.setOnScrimReturn(() -> setPostExpanded(page, cell, message, expand)));
        final String skipLanguage = dontTranslateLanguage(page, message);
        if (skipLanguage != null) {
            options.add(R.drawable.msg_block2, dontTranslateText(skipLanguage), () -> dontTranslate(skipLanguage)).makeMultiline(false);
        }
        options.add(R.drawable.msg_share, getString(R.string.ShareFile), () -> forward(page, message, messages));
        int menuHeight = (recommended ? dp(FEEDBACK_ROW + 8) : 0) + dp(skipLanguage == null ? 96 : 144) + dp(16);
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
        float scale = Math.min((width - dp(16)) / (float) width, (available - menuHeight - dp(16)) / (float) height);
        scale = Math.max(.3f, scale);
        float radius = dp(22) / scale;
        FeedState menuState = feeds[page];
        menuState.postMenu = options;
        menuState.menuPost = message;
        options.setOnDismiss(() -> {
            if (menuState.postMenu == options) {
                menuState.postMenu = null;
                menuState.menuPost = null;
            }
        });
        options.setScrimViewBackground(new CardBackground(getThemedColor(Theme.key_windowBackgroundWhite), radius, scale))
            .setMenuGlassRadius(dp(22))
            .menuFollowsMovingScrim()
            .moveScrimNearPlace()
            .setMenuGlassShadowAlpha(.5f)
            .setRoundRadius((int) radius)
            .setBlur(true)
            .allowMoveScrim()
            .setMoveScrimScale(scale)
            .setMoveScrimScrollable()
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

        private final float scale;

        CardBackground(int color, float radius) {
            this(color, radius, 1f);
        }

        CardBackground(int color, float radius, float scale) {
            paint.setColor(color);
            this.radius = radius;
            this.scale = scale;
        }

        @Override public void draw(Canvas canvas) {
            rect.set(getBounds());
            paint.setShadowLayer(dp(4) / scale, 0, 0, Theme.multAlpha(0x13000000, progress));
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
        TLGen_Chat chat = getMessagesController().getChat(-message.getDialogId());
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
        if (page == ADDED || !mayShowPost(page, message)) return;
        if (interesting) {
            report(feedEvent(page, message, FeedTelemetry.Event.LIKE, null));
            NewsIcons.showFeedback(this, true, getString(R.string.NewsInterestingDone));
            return;
        }
        final int[] remaining = {2};
        final WeakReference<NewsActivity> screen = new WeakReference<>(this);
        final Runnable answered = () -> {
            NewsActivity owner = screen.get();
            if (--remaining[0] == 0 && owner != null && !owner.destroyed
                    && owner.currentAccount == UserConfig.selectedAccount && owner.isCurrentNewsSession()) {
                owner.refreshForYouOnReturn = true;
                if (!owner.modeParked) owner.applyFeedUpdate(owner::dropUnseenTail);
            }
        };
        if (timed != null) timed.end();
        FeedReports.event(currentAccount, feedEvent(page, message, FeedTelemetry.Event.DISLIKE, null), answered);
        NewsSettings.setChannelHidden(currentAccount, -message.getDialogId(), true, error -> {
            answered.run();
            if (error != null && "HIDDEN_CHANNELS_LIMIT".equals(error.text) && !destroyed) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.error, getString(R.string.NewsHiddenChannelsLimit)).show();
            }
        });
        NewsIcons.showFeedback(this, false, getString(R.string.NewsNotInterestedDone));
    }

    private void forward(int page, MessageObject message, ArrayList<MessageObject> messages) {
        if (!mayShowPost(page, message)) return;
        TLGen_Chat chat = getMessagesController().getChat(-message.getDialogId());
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
        if (!mayShowPost(page, cell.getMessage())) return;
        ArrayList<MessageObject> media = new ArrayList<>(cell.getMedia());
        if (index >= media.size() || getParentActivity() == null) return;
        MessageObject item = media.get(index);
        String kind = FeedReports.mediaKind(item);
        MessageObject post = cell.getMessage();
        FeedTelemetry.Event event = kind != null ? feedEvent(page, post, "open_media", kind) : null;
        MessageObject first = media.get(0);
        PhotoViewer.getInstance().setParentActivity(this);
        boolean opened = PhotoViewer.getInstance().openPhoto(media, index, first.getDialogId(), 0, 0, new PhotoViewer.EmptyPhotoViewerProvider() {
            private ImageReceiver hidden;
            @Override
            public boolean onShowInChat(MessageObject selected) {
                return !mayShowPost(page, selected) || selected.getDialogId() != post.getDialogId();
            }
            @Override
            public void willShowInChat(ChatActivity chat) {
                chat.getArguments().putBoolean("from_news_gallery", true);
                prepareNewsAlbum(chat.getArguments(), post, media);
                prepareChat(page, post, chat);
            }
            @Override
            public void onClose() {
                if (hidden != null) hidden.setVisible(true, true);
                hidden = null;
            }
            @Override
            public PhotoViewer.PlaceProviderObject getPlaceForPhoto(MessageObject messageObject, TLRPC.FileLocation fileLocation, int index, boolean needPreview, boolean closing) {
                if (messageObject == null || !mayShowPost(page, messageObject)) return null;
                for (FeedState state : feeds) {
                    if (state != feeds[page]) continue;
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
                            if (image == null || !image.isAttachedToWindow() || !image.isShown() || image.getAlpha() <= 0f
                                    || !image.getLocalVisibleRect(new android.graphics.Rect())) return null;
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
                            hidden = object.imageReceiver;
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


    private View previewBlur;

    private void preparePreviewBlur() {
        if (fragmentView == null || fragmentView.getWidth() == 0) return;
        if (previewBlur == null) {
            previewBlur = new View(getContext()) {
                @Override public void setAlpha(float alpha) {
                    super.setAlpha(alpha);
                    if (fragmentView != null) fragmentView.invalidate();
                }
            };
            previewBlur.setForeground(new android.graphics.drawable.ColorDrawable(ColorUtils.setAlphaComponent(getThemedColor(Theme.key_windowBackgroundWhite), 100)));
            previewBlur.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            previewBlur.setOnClickListener(v -> finishPreviewFragment());
            ((FrameLayout) fragmentView).addView(previewBlur, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        }
        int w = (int) (fragmentView.getMeasuredWidth() / 9f), h = (int) (fragmentView.getMeasuredHeight() / 9f);
        android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(getThemedColor(Theme.key_windowBackgroundWhite));
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(1f / 9f, 1f / 9f);
        previewBlur.setVisibility(View.GONE);
        fragmentView.draw(canvas);
        Utilities.stackBlurBitmap(bitmap, Math.max(9, Math.max(w, h) / 180));
        previewBlur.setBackground(new android.graphics.drawable.BitmapDrawable(getContext().getResources(), bitmap));
        previewBlur.setAlpha(0f);
        previewBlur.setVisibility(View.VISIBLE);
        previewBlur.bringToFront();
        setMainTabsVisible(false);
    }

    private void setMainTabsVisible(boolean visible) {
        if (getParentLayout() == null) return;
        for (BaseFragment f : getParentLayout().getFragmentStack()) {
            if (f instanceof MainTabsActivity) ((MainTabsActivity) f).setTabsVisibleByTab(visible);
        }
    }

    private void hidePreviewBlur() {
        if (previewBlur != null && previewBlur.getVisibility() == View.VISIBLE) {
            previewBlur.setVisibility(View.GONE);
            previewBlur.setBackground(null);
            setMainTabsVisible(true);
        }
    }

    @Override public void onTransitionAnimationProgress(boolean isOpen, float progress) {
        super.onTransitionAnimationProgress(isOpen, progress);
        if (previewBlur != null && previewBlur.getVisibility() == View.VISIBLE) previewBlur.setAlpha(isOpen ? 1f - progress : progress);
    }

    @Override public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        onFeedNavigationSettled();
        if (isOpen) hidePreviewBlur();
    }

    @Override public void onBecomeFullyHidden() {
        releaseInAppNotificationPanel();
        super.onBecomeFullyHidden();
        if (parentLayout == null || !parentLayout.isInPreviewMode()) hidePreviewBlur();
    }

    private ActionBarMenuSubItem previewItem(ActionBarPopupWindow.ActionBarPopupWindowLayout menu, boolean top, boolean bottom, int icon, CharSequence text, Runnable action) {
        ActionBarMenuSubItem item = new ActionBarMenuSubItem(getParentActivity(), top, bottom, resourceProvider);
        item.setTextAndIcon(text, icon);
        item.setMinimumWidth(160);
        item.setOnClickListener(v -> {
            finishPreviewFragment();
            if (action != null) action.run();
        });
        menu.addView(item);
        return item;
    }

    private static final int FEEDBACK_ROW = 64;

    private LinearLayout feedbackRow(int radius, Runnable interesting, Runnable notInteresting) {
        LinearLayout row = new LinearLayout(getParentActivity());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setMinimumWidth(dp(220));
        row.setMinimumHeight(dp(FEEDBACK_ROW));
        int iconColor = getThemedColor(Theme.key_actionBarDefaultSubmenuItemIcon), textColor = getThemedColor(Theme.key_actionBarDefaultSubmenuItem);
        int selector = getThemedColor(Theme.key_dialogButtonSelector);
        for (int k = 0; k < 2; k++) {
            boolean up = k == 0;
            LinearLayout half = new LinearLayout(getParentActivity());
            half.setOrientation(LinearLayout.VERTICAL);
            half.setGravity(Gravity.CENTER);
            ImageView icon = new ImageView(getParentActivity());
            icon.setImageResource(up ? R.drawable.news_feedback_up : R.drawable.news_feedback_down);
            icon.setColorFilter(new PorterDuffColorFilter(iconColor, PorterDuff.Mode.SRC_IN));
            icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
            half.addView(icon, LayoutHelper.createLinear(30, 30, Gravity.CENTER_HORIZONTAL));
            TextView caption = new TextView(getParentActivity());
            caption.setText(getString(up ? R.string.NewsInteresting : R.string.NewsNotInterested));
            caption.setTextSize(12);
            caption.setTextColor(textColor);
            caption.setSingleLine(true);
            half.addView(caption, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 3, 0, 0));
            float r = dp(radius);
            android.graphics.drawable.GradientDrawable mask = new android.graphics.drawable.GradientDrawable();
            mask.setColor(0xffffffff);
            mask.setCornerRadii(up ? new float[] {r, r, 0, 0, 0, 0, 0, 0} : new float[] {0, 0, r, r, 0, 0, 0, 0});
            half.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(selector), null, mask));
            half.setOnClickListener(v -> (up ? interesting : notInteresting).run());
            row.addView(half, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f));
        }
        return row;
    }

    private void showPostChatPreview(int page, MessageObject message, ArrayList<MessageObject> messages, boolean recommended) {
        if (!mayShowPost(page, message)) return;
        if (getParentActivity() == null || AndroidUtilities.displaySize.x > AndroidUtilities.displaySize.y) return;
        Bundle args = new Bundle();
        args.putLong("chat_id", -message.getDialogId());
        args.putInt("message_id", message.getId());
        if (!getMessagesController().checkCanOpenChat(args, this)) return;
        ActionBarPopupWindow.ActionBarPopupWindowLayout menu = new ActionBarPopupWindow.ActionBarPopupWindowLayout(getParentActivity(), R.drawable.popup_fixed_alert4, resourceProvider, ActionBarPopupWindow.ActionBarPopupWindowLayout.FLAG_SHOWN_FROM_BOTTOM);
        if (recommended) {
            menu.addView(feedbackRow(12, () -> { finishPreviewFragment(); sendFeedback(page, message, true); }, () -> { finishPreviewFragment(); sendFeedback(page, message, false); }),
                LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, FEEDBACK_ROW));
            menu.addView(new ActionBarPopupWindow.GapView(getParentActivity(), resourceProvider), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 8));
        }
        final String skipLanguage = dontTranslateLanguage(page, message);
        if (skipLanguage != null) {
            previewItem(menu, !recommended, false, R.drawable.msg_block2, dontTranslateText(skipLanguage), () -> dontTranslate(skipLanguage)).setMultiline(false);
        }
        previewItem(menu, !recommended && skipLanguage == null, true, R.drawable.msg_share, getString(R.string.ShareFile), () -> forward(page, message, messages));
        haptic();
        preparePreviewBlur();
        carryTranslation(page, message);
        ChatActivity chat = new ChatActivity(args);
        if (presentFragmentAsPreviewWithMenu(chat, menu)) chat.allowExpandPreviewByClick = true;
        else hidePreviewBlur();
    }

    private void setExpandedMode(boolean expanded) {
        setExpandedMode(expanded, false);
    }

    private void setExpandedMode(boolean expanded, boolean pinched) {
        if (expandedMode == expanded) return;
        expandedMode = expanded;
        for (FeedState state : feeds) if (state.list != null) state.list.invalidatePrefetchWindow();
        updateModeToggle(true);
        MessagesController.getGlobalMainSettings().edit().putBoolean(EXPANDED_KEY, expanded).apply();
        haptic();
        for (int page = 0; page < feeds.length; page++) {
            if (!pinched) anchors[page] = captureCentredAnchor(page);
            else if (anchors[page] != null) anchors[page].corrSet = false;
        }
        float target = expanded ? 1f : 0f;
        for (MorphValue row : rowModes.values()) row.animateTo(target);
        mode.animateTo(target);
        if (!NewsHints.isPinchHintDone(currentAccount) && !pinchHintFolding) {
            for (int page = 0; page < 2; page++) update(feeds[page]);
        }
    }

    private boolean setPostExpanded(int page, FeedItemCell cell, MessageObject expected, boolean expand) {
        FeedState state = feeds[page];
        MessageObject bound = cell.getMessage();
        if (destroyed || modeParked || isPaused() || !mayShowPost(page, expected)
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

    private static boolean isShowMoreOnScreen(FeedItemCell cell) {
        if (!(cell.getParent() instanceof View)) return true;
        final View list = (View) cell.getParent();
        final float bottom = cell.getY() + cell.getShowMoreBottom();
        return bottom <= list.getHeight() - list.getPaddingBottom() && bottom >= list.getPaddingTop();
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
        float topF;
        if (anchor.pinch) {
            float height = heightAt(view, -1);
            topF = anchor.focal - anchor.frac * height;
            float expanding = anchor.fromValue >= 1f ? 0f : Math.max(0f, Math.min(1f, (mode.value - anchor.fromValue) / (1f - anchor.fromValue)));
            float low = anchor.visibleTop - (1f - expanding) * Math.max(0f, anchor.visibleTop - anchor.fromTop);
            float high = anchor.visibleBottom + (1f - expanding) * Math.max(0f, anchor.fromBottom - anchor.visibleBottom);
            if (topF + height > high) topF = high - height;
            if (topF < low) topF = low;
        } else if (anchor.row != null) {
            MorphValue row = anchor.row;
            float travelled = row.target == anchor.from ? 1f : Math.max(0f, Math.min(1f, (row.value - anchor.from) / (row.target - anchor.from)));
            topF = AndroidUtilities.lerp(anchor.top, Math.max(list.getPaddingTop(), anchor.top), travelled);
        } else {
            if (!anchor.corrSet) {
                float finalTop = anchor.centre + anchor.midOffset - heightAt(view, mode.target) / 2f;
                anchor.corr = Math.round(finalTop) - finalTop;
                anchor.corrSet = true;
            }
            topF = anchor.centre + anchor.midOffset - heightAt(view, -1) / 2f + anchor.corr;
        }
        anchor.topF = topF;
        anchor.hasTopF = true;
        list.layoutManager.scrollToPositionWithOffset(anchor.position, Math.round(topF) - list.getPaddingTop());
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
        if (!running) {
            Arrays.fill(anchors, null);
            if (!pendingFeedUpdates.isEmpty()) onFeedNavigationSettled();
            for (FeedState state : feeds) if (state.list instanceof FeedList) ((FeedList) state.list).applyFractions();
            for (int page = 0; page < feeds.length; page++) {
                prefetch(page);
            }
        }
    }

    private boolean isPinching() {
        for (FeedState state : feeds) if (state.list instanceof FeedList && ((FeedList) state.list).pinching) return true;
        return false;
    }



    private void beginPinch(int page, float focalY) {
        mode.track(mode.value);
        for (int p = 0; p < feeds.length; p++) if (p != page) anchors[p] = captureCentredAnchor(p);
        Anchor anchor = capturePinchAnchor(page, focalY);
        anchors[page] = anchor != null ? anchor : captureCentredAnchor(page);
    }

    private Anchor capturePinchAnchor(int page, float focalY) {
        UniversalRecyclerView list = feeds[page].list;
        if (list == null) return null;
        View best = null;
        float bestDistance = Float.MAX_VALUE;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (list.getChildAdapterPosition(child) == RecyclerView.NO_POSITION) continue;
            float top = child.getTop() + child.getTranslationY(), bottom = top + heightAt(child, -1);
            float distance = focalY < top ? top - focalY : focalY > bottom ? focalY - bottom : 0f;
            if (distance < bestDistance) {
                bestDistance = distance;
                best = child;
            }
        }
        if (best == null) return null;
        float top = best.getTop() + best.getTranslationY(), height = heightAt(best, -1);
        Anchor anchor = new Anchor();
        anchor.pinch = true;
        anchor.position = list.getChildAdapterPosition(best);
        anchor.focal = focalY;
        anchor.frac = height > 0 ? Math.max(0f, Math.min(1f, (focalY - top) / height)) : 0f;
        anchor.fromValue = mode.value;
        anchor.fromTop = top;
        anchor.fromBottom = top + height;
        anchor.visibleTop = pinchVisibleTop(page);
        anchor.visibleBottom = list.getHeight() - list.getPaddingBottom();
        return anchor;
    }

    private void pinchTo(int page, float value, float focalY) {
        Anchor anchor = anchors[page];
        boolean moved = anchor != null && anchor.pinch && anchor.focal != focalY;
        if (moved) anchor.focal = focalY;
        if (mode.value != value) mode.track(value);
        else if (moved) applyAnchor(page);
    }

    private void endPinch(int page, boolean expand, float velocity) {
        boolean switching = expand != expandedMode;
        float target = expand ? 1f : 0f;
        mode.release(switching ? target : mode.target, velocity);
        if (switching) {
            finishPinchHint();
            setExpandedMode(expand, true);
        }
    }

    private float pinchVisibleTop(int page) {
        FeedState state = feeds[page];
        UniversalRecyclerView list = state.list;
        int[] at = new int[2];
        list.getLocationInWindow(at);
        float listY = at[1];
        float top = getHeaderHeight();
        if (fragmentView != null) {
            fragmentView.getLocationInWindow(at);
            top += at[1] - listY;
        } else {
            top -= listY;
        }
        View pill = state.newPostsPill, button = state.newPostsContent;
        if (pill != null && button != null && Boolean.TRUE.equals(state.newPostsPillVisible) && button.isAttachedToWindow()) {
            pill.getLocationInWindow(at);
            float pillTop = at[1] - pill.getTranslationY() + pill.getHeight() * (pill.getScaleY() - 1f) / 2f;
            float bottom = pillTop + button.getTop() + button.getHeight() - listY;
            top = Math.max(top, bottom);
        }
        return top + dp(6);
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
            if (page == 0) trackForYouOnView(on && !isPaused() && !searching);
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
        final int topInset = list == null ? 0 : Math.max(list.getPaddingTop(), getNotificationBottom(page));
        for (int i = 0; list != null && i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            if (!(child instanceof FeedItemCell) || ((FeedItemCell) child).getMessage() == null || child.getAlpha() < .5f) continue;
            FeedItemCell cell = (FeedItemCell) child;
            MessageObject post = cell.getMessage();
            if (!mayShowPost(page, post)) continue;
            float top = list.getTranslationY() + child.getY();
            FeedTelemetry.Attribution rec = slate(state, post);
            FeedTelemetry.Entry entry = FeedTelemetry.inView(post.getDialogId(), postId(state, post), post.messageOwner.grouped_id, top, top + child.getHeight(),
                topInset, list.getHeight() - Math.max(list.getPaddingBottom(), imeHeight), (rec != null ? rec : NO_SLATE).with(layout(page, cell)));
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
        TLGen_Chat chat = getMessagesController().getChat(-message.getDialogId());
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

    private static float heightAt(View view, float progress) {
        if (view instanceof FeedItemCell) return ((FeedItemCell) view).getHeightAt(progress < 0 ? ((FeedItemCell) view).getProgress() : progress);
        return view.getHeight();
    }

    private boolean isMorphRunning() {
        if (mode.isRunning()) return true;
        for (MorphValue row : rowModes.values()) if (row.isRunning()) return true;
        for (MorphValue value : showMore.values()) if (value.isRunning()) return true;
        return false;
    }

    private static class Anchor {
        float topF, corr;
        boolean hasTopF, corrSet;
        int position;
        float centre, midOffset;
        MorphValue row;
        int top;
        float from;
        boolean pinch;
        float focal, frac, fromValue, fromTop, fromBottom, visibleTop, visibleBottom;
    }

    private final class MorphValue {
        private static final float ARRIVE_PAST = .004f;

        float value, target;
        private SpringAnimation spring;
        private boolean rising, arrived;
        private boolean tracking;

        MorphValue(float value, float target) {
            this.value = value;
            this.target = target;
        }

        boolean isRunning() {
            return tracking || spring != null && spring.isRunning();
        }

        void track(float to) {
            tracking = true;
            if (spring != null && spring.isRunning()) spring.cancel();
            if (value == to) return;
            value = to;
            onMorphFrame();
        }

        void release(float to, float velocity) {
            if (!tracking) {
                animateTo(to);
                return;
            }
            tracking = false;
            if (value == to) {
                target = to;
                onMorphEnd();
                return;
            }
            animateTo(to);
            if (spring.isRunning()) spring.setStartVelocity(velocity);
        }

        void animateTo(float to) {
            tracking = false;
            target = to;
            if (spring == null) {
                spring = new SpringAnimation(new FloatValueHolder(value));
                spring.setSpring(new SpringForce(to).setStiffness(MORPH_STIFFNESS).setDampingRatio(SpringForce.DAMPING_RATIO_NO_BOUNCY));
                spring.setMinimumVisibleChange(1f / 1000f);
                spring.addUpdateListener((animation, v, velocity) -> {
                    if (rising ? v >= target : v <= target) {
                        arrived = true;
                        spring.cancel();
                        return;
                    }
                    value = v;
                    onMorphFrame();
                });
                spring.addEndListener((animation, canceled, v, velocity) -> {
                    if (spring != animation) return;
                    value = arrived ? target : v;
                    arrived = false;
                    onMorphEnd();
                });
            }
            if (!spring.isRunning()) {
                if (value == to) return;
                spring.setStartValue(value);
            }
            rising = to > value;
            spring.animateToFinalPosition(rising ? to + ARRIVE_PAST : to - ARRIVE_PAST);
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

    private static final boolean ROW_SWIPE_ENABLED = false;

    private class FeedList extends UniversalRecyclerView implements FeedItemCell.Host {
        private final int page;
        private final int touchSlop;
        private final android.graphics.Rect visiblePosts = new android.graphics.Rect();
        private ViewTreeObserver.OnPreDrawListener firstPageReady;

        private FeedItemCell swipeCell;
        private float swipeDownX, swipeDownY, swipeOffset;
        private boolean swipeCandidate, swiping, swipeReached, swipeExpands;
        private ValueAnimator swipeReturn;
        private float drawnCollapse = -1;

        @Override protected void dispatchDraw(Canvas canvas) {
            if (page != SEARCH && pager != null && page == pager.getCurrentPosition()) {
                final float collapse = searchFieldCollapse(page);
                if (collapse != drawnCollapse) {
                    drawnCollapse = collapse;
                    updateSearchField();
                }
            }
            super.dispatchDraw(canvas);
        }

        FeedList(Context context, int page, Utilities.Callback2<ArrayList<UItem>, UniversalAdapter> fillItems, Utilities.Callback5<UItem, View, Integer, Float, Float> onClick, Utilities.Callback5Return<UItem, View, Integer, Float, Float, Boolean> onLongClick) {
            super(context, currentAccount, classGuid, fillItems, onClick, onLongClick, resourceProvider);
            adapter.setDetectMoves(false);
            this.page = page;
            touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
            setLayoutManager(layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false) {
                @Override public boolean canScrollVertically() {
                    return !isFullPageLoading(page) && super.canScrollVertically();
                }
            });
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            prepareFirstPage();
        }

        private ValueAnimator sourceFade;

        private void fadeSources(boolean incoming) {
            ValueAnimator previous = sourceFade;
            sourceFade = android.animation.ObjectAnimator.ofFloat(this, View.ALPHA, incoming ? 1f : 0f);
            if (previous != null) previous.cancel();
            sourceFade.setDuration(incoming ? 320 : 160);
            sourceFade.setInterpolator(incoming ? CubicBezierInterpolator.EASE_OUT_QUINT : CubicBezierInterpolator.EASE_OUT);
            sourceFade.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator animation) {
                    if (animation != sourceFade) return;
                    sourceFade = null;
                    if (destroyed || feeds[ADDED].list != FeedList.this) return;
                    if (incoming) {
                        onFeedNavigationSettled();
                        return;
                    }
                    sourcesFrozenOut = null;
                    adapter.update(false);
                    scrollToPosition(0);
                    if (!feeds[ADDED].refreshing) {
                        setTranslationY(dp(12));
                        animate().translationY(0).setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).start();
                    }
                    fadeSources(true);
                    glassEngine.invalidate();
                }
            });
            sourceFade.start();
        }

        private float prepareVisiblePosts() {
            if (getWindowVisibility() != VISIBLE || !getLocalVisibleRect(visiblePosts)) return 0f;
            float alpha = 1f;
            for (View v = this; v != null; v = v.getParent() instanceof View parent ? parent : null) {
                alpha *= v.getAlpha();
            }
            int top = Math.round(getNewPostsPillTop(page));
            visiblePosts.top = Math.max(visiblePosts.top, top);
            visiblePosts.bottom = Math.min(visiblePosts.bottom, getHeight() - getPaddingBottom());
            return visiblePosts.isEmpty() ? 0f : alpha;
        }

        private boolean isVisiblePost(FeedItemCell cell, float alpha) {
            return cell.getMessage() != null && !cell.isScrimHidden() && cell.getVisibility() == VISIBLE
                    && Math.round(255 * alpha * cell.getAlpha()) > 0 && cell.getY() < visiblePosts.bottom
                    && cell.getY() + cell.getHeight() > visiblePosts.top + dp(1);
        }

        private boolean hasVisiblePost() {
            float alpha = prepareVisiblePosts();
            if (alpha <= 0f) return false;
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i) instanceof FeedItemCell cell && isVisiblePost(cell, alpha)) return true;
            }
            return false;
        }

        private boolean isSelectedPage() {
            return !isPaused() && !modeParked && pager != null && pager.getCurrentPosition() == page
                    && (newsModeHost == null || newsModeHost.getCurrentVisibleFragment() == NewsActivity.this);
        }

        void prepareFirstPage() {
            FeedState state = feeds[page];
            if (page == SEARCH || state.initialPagePresented) return;
            if (state.items.isEmpty()) {
                removeFirstPageListener();
                setAlpha(1f);
                return;
            }
            setAlpha(0f);
            if (!isAttachedToWindow() || firstPageReady != null) return;
            firstPageReady = () -> {
                if (state.list != this || destroyed || state.items.isEmpty() || !hasOfficialNewsAccess()
                        || newsNotificationOwner != getUserConfig().getClientUserId()
                        || newsNotificationSession != InAppNotifications.session(currentAccount)) {
                    removeFirstPageListener();
                    setAlpha(1f);
                    return true;
                }
                if (!isSelectedPage() || searchResultsVisible || isFeedNavigationRunning() || hasPendingAdapterUpdates()
                        || !isShown() || getWindowVisibility() != VISIBLE || !getLocalVisibleRect(visiblePosts)) return true;
                int top = Math.max(visiblePosts.top, Math.round(getNewPostsPillTop(page)));
                int bottom = Math.min(visiblePosts.bottom, getHeight() - getPaddingBottom());
                for (int i = 0; top < bottom && i < getChildCount(); i++) {
                    View row = getChildAt(i);
                    if (row.getHeight() == 0 || getChildAdapterPosition(row) == NO_POSITION
                            || row.getBottom() <= top || row.getTop() >= bottom) continue;
                    removeFirstPageListener();
                    state.initialPagePresented = true;
                    if (rowAnimationsEnabled()) {
                        animate().alpha(1f).setDuration(150).setInterpolator(CubicBezierInterpolator.DEFAULT)
                                .withLayer().setUpdateListener(a -> glassEngine.invalidate())
                                .withEndAction(NewsActivity.this::onFeedNavigationSettled).start();
                    } else {
                        setAlpha(1f);
                        post(NewsActivity.this::onFeedNavigationSettled);
                    }
                    break;
                }
                return true;
            };
            getViewTreeObserver().addOnPreDrawListener(firstPageReady);
        }

        private void removeFirstPageListener() {
            if (firstPageReady != null && getViewTreeObserver().isAlive()) {
                getViewTreeObserver().removeOnPreDrawListener(firstPageReady);
            }
            firstPageReady = null;
        }

        @Override public float getExpandProgress(MessageObject message) {
            return expandProgress(page, message);
        }

        @Override public int getTranslateState(MessageObject message) {
            return page == 0 ? translator().state(message.messageOwner) : NewsTranslator.STATE_NONE;
        }

        @Override public String getTranslateFrom(MessageObject message) {
            return page == 0 ? translator().sourceLanguage(message.messageOwner) : null;
        }

        @Override public void toggleTranslation(MessageObject message) {
            if (page == 0) translator().toggleOriginal(message.messageOwner);
        }

        @Override public float getShowMoreProgress(MessageObject message) {
            MorphValue value = showMore.get(postKey(page, message));
            return value != null ? value.value : 0f;
        }

        private final NewsLinks links = new NewsLinks(NewsActivity.this, resourceProvider, this::onLink);

        @Override public void openLink(LinkSpanDrawable.LinksTextView body, MessageObject message, ArrayList<MessageObject> album, ClickableSpan span) {
            if (!mayShowPost(page, message)) return;
            links.onClick(body, message, album, span);
        }

        @Override public void copyMono(MessageObject message, org.telegram.ui.Components.URLSpanMono span) {
            if (!mayShowPost(page, message)) return;
            links.copyMono(message, span);
        }

        @Override public void onLinkLongPress(LinkSpanDrawable.LinksTextView body, MessageObject message, ArrayList<MessageObject> album, ClickableSpan span) {
            if (isRowMorphing(page, message)) return;
            if (!mayShowPost(page, message)) return;
            links.onLongClick(body, message, album, span);
        }

        @Override public boolean onLink(MessageObject message, ClickableSpan span) {
            if (!mayShowPost(page, message)) return true;
            boolean mention = span instanceof URLSpanUserMention;
            TLGen_User user = mention ? getMessagesController().getUser(Utilities.parseLong(((URLSpanUserMention) span).getURL())) : null;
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

        private ValueAnimator prependSearch;
        private float presentedCollapse() {
            float collapse = searchFieldCollapse(page);
            return prependSearch == null ? collapse : Math.min(collapse, (float) prependSearch.getAnimatedValue());
        }

        private void animateSearchAfterPrepend() {
            if (prependSearch != null || searchField == null || searching || !isSelectedPage()
                    || !isShown() || getScrollState() != SCROLL_STATE_IDLE || !rowAnimationsEnabled()) return;
            float from = searchFieldCollapse(page);
            int end = dp(DialogsActivity.SEARCH_FIELD_HEIGHT);
            if (from >= end) return;
            ValueAnimator animator = ValueAnimator.ofFloat(from, end);
            prependSearch = animator;
            animator.setDuration(190);
            animator.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            animator.addUpdateListener(a -> {
                if (a.getAnimatedFraction() >= 1f) prependSearch = null;
                updateSearchField();
            });
            animator.start();
        }

        private void endPrependSearch() {
            if (prependSearch != null) {
                prependSearch.cancel();
                prependSearch = null;
            }
        }

        private float scrollStartCollapse = -1f;
        private boolean scrollFrameReady;

        @Override public void prepareForFastScroll() {
            scrollStartCollapse = presentedCollapse();
            endPrependSearch();
            scrollFrameReady = false;
            super.prepareForFastScroll();
        }

        private int searchOrigin() {
            int stock = feeds[page].stockNotificationTop;
            return stock >= 0 ? stock : getPaddingTop();
        }

        @Override public boolean drawChild(Canvas canvas, View child, long drawingTime) {
            if (child instanceof FeedItemCell cell
                    && ((!capturing && cell.isScrimHidden()) || !mayShowPost(page, cell.getMessage()))) return false;
            return super.drawChild(canvas, child, drawingTime);
        }

        @Override protected boolean canHighlightChildAt(View child, float x, float y) {
            return !(child instanceof FeedItemCell && ((FeedItemCell) child).isInGallery(x, y)) && super.canHighlightChildAt(child, x, y);
        }

        @Override public void onChildAttachedToWindow(View child) {
            super.onChildAttachedToWindow(child);
            if (child instanceof FeedItemCell) {
                ((FeedItemCell) child).checkFontSize();
                ((FeedItemCell) child).syncProgress();
            }
        }

        private int prefetchedFrom = -1, prefetchRevision;
        private boolean waitingForPrefetchDraw, prefetchPosted, checkingPrefetch;
        private final Runnable expirePrefetchDraw = this::stopWaitingForPrefetchDraw;
        private final Runnable collectAfterDraw = () -> collectPrefetch(this);
        private final ViewTreeObserver.OnDrawListener prefetchDraw = () -> {
            if (!prefetchPosted) prefetchPosted = post(collectAfterDraw);
        };

        private void invalidatePrefetchWindow() {
            prefetchedFrom = -1;
            prefetchRevision++;
        }

        private void stopWaitingForPrefetchDraw() {
            if (waitingForPrefetchDraw && getViewTreeObserver().isAlive()) {
                getViewTreeObserver().removeOnDrawListener(prefetchDraw);
            }
            waitingForPrefetchDraw = prefetchPosted = false;
            removeCallbacks(collectAfterDraw);
            removeCallbacks(expirePrefetchDraw);
        }

        private boolean fractionsApplied;
        private boolean pinAddedTopUntilLayout;


        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            boolean itemsChanged = hasPendingAdapterUpdates();
            super.onLayout(changed, l, t, r, b);
            pinAddedTopUntilLayout = false;
            applyFractions();
            if (page != SEARCH && feeds[page].list == this) {
                if (page == ADDED) scheduleAddedHeadCheck();
                if (itemsChanged) updateSearchField();
                if (itemsChanged || page == 0 && (feeds[page].unseenHeadRows > 0 || Boolean.TRUE.equals(feeds[page].newPostsPillVisible))) {
                    updateNewPostsPill(page, true);
                }
            }
            if (!selectorRect.isEmpty() && selectorView != null && selectorView.getParent() == this) {
                selectorRect.set(selectorView.getLeft(), selectorView.getTop(), selectorView.getRight(), selectorView.getBottom());
                if (selectorDrawable != null) selectorDrawable.setBounds(selectorRect);
            }
        }

        private void applyFractions() {
            boolean running = isMorphRunning();
            if (!running && !fractionsApplied) return;
            int count = getChildCount();
            if (count == 0) return;
            if (!running) {
                for (int i = 0; i < count; i++) getChildAt(i).setTranslationY(0);
                fractionsApplied = false;
                return;
            }
            Anchor anchor = anchors[page];
            View ref = anchor != null && anchor.hasTopF ? layoutManager.findViewByPosition(anchor.position) : null;
            float refTop;
            if (ref != null) {
                refTop = ref.getTop() + (anchor.topF - Math.round(anchor.topF));
            } else {
                ref = getChildAt(0);
                refTop = ref.getTop();
            }
            int index = indexOfChild(ref);
            float y = refTop;
            for (int i = index; i < count; i++) {
                View child = getChildAt(i);
                child.setTranslationY(y - child.getTop());
                y += heightAt(child, -1);
            }
            y = refTop;
            for (int i = index - 1; i >= 0; i--) {
                View child = getChildAt(i);
                y -= heightAt(child, -1);
                child.setTranslationY(y - child.getTop());
            }
            fractionsApplied = true;
        }

        boolean isSwipeCandidate() {
            return swipeCandidate || swiping;
        }

        private static final float PINCH_FULL = 2.2f;
        private static final float PINCH_COMMIT = .35f;
        private static final int PINCH_FLING_DP = 300, PINCH_FLING_MIN_DP = 12;
        private boolean pinching, pinchCancelSent, pinchHeld;
        private float pinchFromSpan, pinchFromValue, pinchFocalShift, pinchStartSpan;
        private VelocityTracker pinchTracker;

        private float pinchSpan(MotionEvent e, int skip) {
            float x0 = 0, y0 = 0;
            int found = 0;
            for (int i = 0; i < e.getPointerCount() && found < 2; i++) {
                if (i == skip) continue;
                if (found == 0) {
                    x0 = e.getX(i);
                    y0 = e.getY(i);
                } else {
                    return (float) Math.hypot(e.getX(i) - x0, e.getY(i) - y0);
                }
                found++;
            }
            return 0f;
        }

        private float pinchFocal(MotionEvent e, int skip) {
            float sum = 0;
            int found = 0;
            for (int i = 0; i < e.getPointerCount() && found < 2; i++) {
                if (i == skip) continue;
                sum += e.getY(i);
                found++;
            }
            return found > 0 ? sum / found : 0f;
        }

        private void holdPinch(MotionEvent e, int skip, boolean begin) {
            float focal = pinchFocal(e, skip);
            if (begin) {
                beginPinch(page, focal);
                pinchFocalShift = 0f;
                if (pinchTracker == null) pinchTracker = VelocityTracker.obtain();
                pinchTracker.clear();
                pinchTracker.addMovement(e);
                pinchStartSpan = pinchSpan(e, skip);
            } else {
                Anchor anchor = anchors[page];
                pinchFocalShift = anchor != null && anchor.pinch ? anchor.focal - focal : 0f;
            }
            pinchHeld = true;
            pinchFromSpan = Math.max(dp(16), pinchSpan(e, skip));
            pinchFromValue = mode.value;
        }

        private void movePinch(MotionEvent e) {
            float span = pinchSpan(e, -1);
            if (span <= 0) return;
            float value = pinchFromValue + (float) (Math.log(span / pinchFromSpan) / Math.log(PINCH_FULL));
            value = Math.max(0f, Math.min(1f, value));
            pinchTo(page, value, pinchFocal(e, -1) + pinchFocalShift);
        }

        private float pinchSpanVelocity(MotionEvent e) {
            if (pinchTracker == null || e.getPointerCount() < 2) return 0f;
            pinchTracker.computeCurrentVelocity(1000);
            int a = e.getPointerId(0), b = e.getPointerId(1);
            float dx = e.getX(1) - e.getX(0), dy = e.getY(1) - e.getY(0), length = (float) Math.hypot(dx, dy);
            if (length <= 0) return 0f;
            float vx = pinchTracker.getXVelocity(b) - pinchTracker.getXVelocity(a), vy = pinchTracker.getYVelocity(b) - pinchTracker.getYVelocity(a);
            return (vx * dx + vy * dy) / length;
        }

        private void letGoPinch(MotionEvent e) {
            if (!pinchHeld) return;
            pinchHeld = false;
            float spanVelocity = pinchSpanVelocity(e), span = Math.max(dp(16), pinchSpan(e, -1));
            float velocity = (float) (spanVelocity / span / Math.log(PINCH_FULL));
            float from = mode.target, toward = from > .5f ? -1f : 1f;
            float travelled = (mode.value - from) * toward;
            float flick = spanVelocity * toward, moved = (span - pinchStartSpan) * toward;
            boolean commit;
            if (flick >= dp(PINCH_FLING_DP)) commit = moved >= dp(PINCH_FLING_MIN_DP) || travelled >= PINCH_COMMIT;
            else if (flick <= -dp(PINCH_FLING_DP)) commit = false;
            else commit = travelled >= PINCH_COMMIT;
            endPinch(page, commit ? from < .5f : from > .5f, velocity);
        }

        private boolean handlePinch(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pinching = pinchCancelSent = pinchHeld = false;
                return false;
            }
            if (action == MotionEvent.ACTION_POINTER_DOWN && !pinching && e.getPointerCount() == 2 && !swiping && !isFullPageLoading(page)) {
                if (pinchSpan(e, -1) < dp(16)) return false;
                pinching = true;
                swipeCandidate = false;
                stopScroll();
                cancelClickRunnables(true);
                getParent().requestDisallowInterceptTouchEvent(true);
                holdPinch(e, -1, true);
                return true;
            }
            if (!pinching) return false;
            if (pinchTracker != null) pinchTracker.addMovement(e);
            if (action == MotionEvent.ACTION_POINTER_DOWN) {
                if (e.getPointerCount() == 2 && !pinchHeld) holdPinch(e, -1, true);
                else if (pinchHeld) holdPinch(e, -1, false);
            } else if (action == MotionEvent.ACTION_MOVE && e.getPointerCount() >= 2) {
                if (pinchHeld) movePinch(e);
            } else if (action == MotionEvent.ACTION_POINTER_UP) {
                if (e.getPointerCount() == 2) letGoPinch(e);
                else if (pinchHeld) holdPinch(e, e.getActionIndex(), false);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                letGoPinch(e);
                pinching = false;
                if (pinchTracker != null) {
                    pinchTracker.recycle();
                    pinchTracker = null;
                }
            }
            return true;
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if (handlePinch(e)) return true;
            if (handleSwipe(e)) return true;
            return super.onInterceptTouchEvent(e);
        }

        private boolean holdingGesture, holdCancelled;

        void holdGesture() {
            holdingGesture = true;
            holdCancelled = false;
            stopScroll();
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) holdingGesture = false;
            if (!holdingGesture) return super.dispatchTouchEvent(e);
            if (!holdCancelled) {
                holdCancelled = true;
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);
                cancel.recycle();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) holdingGesture = false;
            return true;
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (handlePinch(e)) {
                if (!pinchCancelSent) {
                    pinchCancelSent = true;
                    MotionEvent cancel = MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.onTouchEvent(cancel);
                    cancel.recycle();
                }
                return true;
            }
            if (swiping) {
                handleSwipe(e);
                return true;
            }
            if (e.getActionMasked() != MotionEvent.ACTION_DOWN && handleSwipe(e)) {
                MotionEvent cancel = MotionEvent.obtain(e);
                cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.onTouchEvent(cancel);
                cancel.recycle();
                return true;
            }
            return super.onTouchEvent(e);
        }

        private boolean handleSwipe(MotionEvent e) {
            int action = e.getActionMasked();
            float direction = LocaleController.isRTL ? -1 : 1;
            if (action == MotionEvent.ACTION_DOWN) {
                swipeCandidate = swiping = false;
                float zone = getWidth() * .35f;
                boolean inZone = LocaleController.isRTL ? e.getX() > getWidth() - zone : e.getX() < zone;
                View child = findChildViewUnder(e.getX(), e.getY());
                if (ROW_SWIPE_ENABLED && inZone && child instanceof FeedItemCell && getScrollState() == SCROLL_STATE_IDLE && (swipeReturn == null || !swipeReturn.isRunning())) {
                    FeedItemCell cell = (FeedItemCell) child;
                    if (cell.getMessage() != null && !isRowMorphing(page, cell.getMessage())) {
                        swipeCell = cell;
                        swipeCandidate = true;
                        swipeDownX = e.getX();
                        swipeDownY = e.getY();
                    }
                }
                return false;
            }
            if (action == MotionEvent.ACTION_MOVE) {
                float dx = (e.getX() - swipeDownX) * direction, dy = e.getY() - swipeDownY;
                if (swiping) {
                    setSwipeOffset(dx);
                    return true;
                }
                if (!swipeCandidate) return false;
                if (dx < -touchSlop || Math.abs(dy) > touchSlop && Math.abs(dy) >= Math.abs(dx)) {
                    swipeCandidate = false;
                    return false;
                }
                if (dx > touchSlop && dx > Math.abs(dy) * 1.5f) {
                    swipeCandidate = false;
                    swiping = true;
                    swipeReached = false;
                    swipeExpands = !isRowExpanded(page, swipeCell.getMessage());
                    swipeDownX = e.getX() - touchSlop * direction;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    cancelClickRunnables(true);
                    setSwipeOffset(touchSlop);
                    return true;
                }
                return false;
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                swipeCandidate = false;
                if (!swiping) return false;
                swiping = false;
                finishSwipe(action == MotionEvent.ACTION_UP && swipeReached);
                return true;
            }
            return false;
        }

        private void setSwipeOffset(float dx) {
            float threshold = dp(FeedItemCell.SWIPE_THRESHOLD);
            float offset = Math.max(0, dx);
            if (offset > threshold) offset = threshold + (offset - threshold) * .3f;
            swipeOffset = offset;
            boolean reached = offset >= threshold;
            if (reached != swipeReached) {
                swipeReached = reached;
                if (reached) haptic();
            }
            swipeCell.setSwipe(offset, swipeExpands);
        }

        private void finishSwipe(boolean commit) {
            FeedItemCell cell = swipeCell;
            MessageObject message = cell.getMessage();
            boolean expands = swipeExpands;
            if (commit) toggleRow(page, cell);
            if (swipeReturn != null) swipeReturn.cancel();
            swipeReturn = ValueAnimator.ofFloat(swipeOffset, 0f);
            swipeReturn.addUpdateListener(a -> {
                if (cell.getMessage() == message) cell.setSwipe((float) a.getAnimatedValue(), expands);
            });
            swipeReturn.setDuration(commit ? 315 : 300);
            swipeReturn.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            swipeReturn.start();
        }

        @Override public void onChildDetachedFromWindow(View child) {
            if (fractionsApplied) child.setTranslationY(0);
            super.onChildDetachedFromWindow(child);
        }

        @Override protected void onDetachedFromWindow() {
            endPrependSearch();
            removeFirstPageListener();
            if (page != SEARCH) {
                animate().cancel();
                setAlpha(1f);
            }
            if (sourceFade != null) {
                ValueAnimator previous = sourceFade;
                sourceFade = null;
                previous.cancel();
                if (feeds[ADDED].list == this) {
                    sourcesFrozenOut = null;
                    if (!destroyed && !modeParked) onFeedNavigationSettled();
                }
            }
            if (swipeReturn != null) swipeReturn.cancel();
            swipeCandidate = swiping = false;
            cancelPrefetches(this, false);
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
        field.setupBlurredBackground(getBaseSimpleGlass().factory.create(field).setColorProvider(headerGlassColors(false)));
        field.setBlurredBackgroundVisibility(0f);
        field.editText.setOnFocusChangeListener((v, hasFocus) -> {
            if (field == searchField && hasFocus) openSearch();
        });
        field.setCloseButtonOnClickListener(() -> {
            if (field == searchField) closeSearch();
        });
        field.setCloseButtonHideDuration(80);
        field.editText.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                if (field == searchField && searching) search(s.toString().trim());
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
        FeedList list = feeds[page].list;
        if (list == null) return 0;
        if (list.scrollStartCollapse >= 0f) {
            if (!list.scrollFrameReady || list.getChildCount() == 0) return list.scrollStartCollapse;
            max = Math.min(max, Math.round(list.scrollStartCollapse));
        } else {
            if (list.getChildCount() == 0) return 0;
            if (list.layoutManager.findFirstVisibleItemPosition() > 0) return max;
        }
        View first = list.layoutManager.findViewByPosition(0);
        if (first == null) return max;
        return Math.max(0f, Math.min(max, list.searchOrigin() - first.getY()));
    }

    private float presentedSearchCollapse(int page) {
        return page >= 0 && page < SEARCH && feeds[page].list != null ? feeds[page].list.presentedCollapse() : 0f;
    }

    private org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider headerGlassColors(boolean tabs) {
        return new org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProviderBuilder(resourceProvider)
            .setBackgroundColor((r, isDark) -> {
                final boolean liquid = org.telegram.messenger.LiteMode.isEnabled(org.telegram.messenger.LiteMode.FLAG_LIQUID_GLASS);
                final float alpha = isDark ? (liquid ? .85f : .76f) : (liquid ? .90f : .85f);
                final int colorBg = Theme.getColor(Theme.key_windowBackgroundWhite, r);
                final int colorTarget = Theme.getColor(Theme.key_glass_targetMainTopPanel, r);
                return BlurredBackgroundProviderImpl.solveSrcColor(colorBg, colorTarget, alpha);
            })
            .setStrokeColorTop(0x11000000, 0x06FFFFFF)
            .setStrokeColorBottom(0x20000000, 0x11FFFFFF)
            .setShadowColor(0x20000000, 0x04FFFFFF)
            .setShadowLayer(AndroidUtilities.dpf2(tabs ? 1.75f : 2.667f), 0, AndroidUtilities.dpf2(tabs ? .6f : .85f))
            .setStrokeWidth(AndroidUtilities.dpf2(.4f), AndroidUtilities.dpf2(.4f))
            .build();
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
        float collapse = AndroidUtilities.lerp(presentedSearchCollapse(current), presentedSearchCollapse(next), offset);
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
            if (simpleActionBar != null) {
                simpleActionBar.setMenuPillAlpha(header);
            }
        }
        View back = simpleActionBar != null ? simpleActionBar.getBackButton() : null;
        if (back != null) {
            back.setAlpha(header);
            back.setVisibility(header > 0 ? View.VISIBLE : View.INVISIBLE);
            simpleActionBar.invalidate();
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
            .setColorProvider(headerGlassColors(true))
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

    private static boolean hasPostRows(ArrayList<UItem> items) {
        for (UItem item : items) if (item.object instanceof MessageObject) return true;
        return false;
    }

    private boolean hasMessageItems(FeedState state) {
        for (Object item : state.items) {
            if (item instanceof MessageObject) return true;
        }
        return false;
    }

    private TLGen_FeedPosition collectCacheMessages(FeedState state, ArrayList<TLRPC.Message> out) {
        TLRPC.Message tail = null;
        int posts = 0;
        for (Object item : state.items) {
            if (!(item instanceof MessageObject)) continue;
            MessageObject main = (MessageObject) item;
            if (!mayShowPost(state == feeds[ADDED] ? ADDED : 0, main)) continue;
            if (++posts > FEED_CACHE_LIMIT) {
                if (state != feeds[ADDED] || tail == null) break;
                TLGen_FeedPosition position = new TLGen_FeedPosition();
                position.peer = tail.peer_id;
                position.date = tail.date;
                position.id = tail.id;
                return position;
            }
            ArrayList<MessageObject> album = state.albums.get(main);
            tail = album != null && !album.isEmpty() ? album.get(0).messageOwner : main.messageOwner;
            if (album != null && !album.isEmpty()) {
                for (MessageObject part : album) {
                    if (part != null && part.messageOwner != null) out.add(part.messageOwner);
                }
            } else if (main.messageOwner != null) {
                out.add(main.messageOwner);
            }
        }
        return state.offset;
    }

    private int trimFeedToCacheLimit(FeedState state, int limit) {
        if (limit <= FEED_CACHE_LIMIT) return 0;
        int initialLimit = limit;
        int posts = 0;
        for (int i = 0; i < limit; i++) {
            Object item = state.items.get(i);
            if (!(item instanceof MessageObject)) continue;
            if (++posts <= FEED_CACHE_LIMIT) continue;
            MessageObject removed = (MessageObject) state.items.remove(i--);
            limit--;
            forgetPost(state, removed);
        }
        return initialLimit - limit;
    }

    private void forgetPost(FeedState state, MessageObject removed) {
        String key = readKey(removed.messageOwner);
        state.seen.remove(key);
        state.unseenPosts.remove(key);
        state.recs.remove(key);
        state.postIds.remove(key);
        ArrayList<MessageObject> album = state.albums.remove(removed);
        if (album != null) {
            for (MessageObject part : album) {
                if (part != null && part.messageOwner != null) {
                    String partKey = feedMessageKey(part.messageOwner);
                    state.messageKeys.remove(partKey);
                    if (state == feeds[ADDED]) addedLivePosts.remove(partKey);
                }
            }
        } else if (removed.messageOwner != null) {
            String partKey = feedMessageKey(removed.messageOwner);
            state.messageKeys.remove(partKey);
            if (state == feeds[ADDED]) addedLivePosts.remove(partKey);
        }
    }

    private void saveFeedCache(int page) {
        if (!canUseOfficialNews()) return;
        if (page != 0 && page != 1) return;
        FeedState state = feeds[page];
        ArrayList<TLRPC.Message> messages = new ArrayList<>();
        TLGen_FeedPosition offset = collectCacheMessages(state, messages);
        getMessagesStorage().putNewsFeedCache(page, messages, offset, state.readPosition);
    }

    private void loadFeedCache(int page) {
        if (page != 0 && page != 1) return;
        FeedState state = feeds[page];
        if (state.cacheLoading || state.cacheLoaded || !canUseOfficialNews()) return;
        final int generation = newsWorkGeneration;
        state.cacheLoading = true;
        getMessagesStorage().getNewsFeedCache(page, cache -> applyFeedUpdate(() -> {
            if (generation != newsWorkGeneration) return;
            state.cacheLoading = false;
            if (!canUseOfficialNews()) return;
            if (page == ADDED && cache != null && cache.readPosition != null
                    && (state.cacheLoaded || !state.items.isEmpty() || cache.messages.isEmpty())
                    && isNewer(cache.readPosition, state.readPosition)) {
                state.readPosition = cache.readPosition;
                updateNewPostsPill(page, false);
            }
            if (state.cacheLoaded) return;
            state.cacheLoaded = true;
            if (cache != null) {
                if (!cache.users.isEmpty()) getMessagesController().putUsers(cache.users, true);
                if (!cache.chats.isEmpty()) getMessagesController().putChats(cache.chats, true);
                if (page == 0 && forYouViewedAt == 0) forYouViewedAt = cache.updatedAt;
                final boolean startOver = page == 0 && !cache.messages.isEmpty() && forYouAway() >= FOR_YOU_START_OVER_MS;
                if (startOver && !state.loaded) state.askNew = true;
                if (state.items.isEmpty() && !cache.messages.isEmpty() && !startOver) {
                    for (TLRPC.Message message : cache.messages) {
                        if (NativeFeedSources.allowsNews(currentAccount, MessageObject.getDialogId(message), page == ADDED)) {
                            addMessage(state, message);
                        }
                    }
                    state.offset = cache.offset;
                    if (cache.readPosition != null && isNewer(cache.readPosition, state.readPosition)) {
                        state.readPosition = cache.readPosition;
                    }
                    state.loaded = true;
                    if (state.list != null) {
                        update(state);
                        if (page == 0) restoreForYouPlace();
                        state.list.post(() -> {
                            if (generation != newsWorkGeneration || !canUseOfficialNews()) return;
                            prefetch(page);
                            updateSearchField();
                            updateNewPostsPill(page, false);
                        });
                    }
                    maybeRefreshOnOpen(page);
                    return;
                }
            }
            if (!state.loaded) {
                loadFeed(page, false);
            } else if (state.wantsOpenRefresh) {
                maybeRefreshOnOpen(page);
            }
        }));
    }

    private void clearFeed(FeedState state) {
        state.items.clear();
        state.messageKeys.clear();
        state.albums.clear();
        state.recs.clear();
        state.postIds.clear();
        state.seen.clear();
        clearNewPosts(state);
        state.emptyView = null;
        state.caughtUpMessage = Utilities.random.nextInt(3);
        state.offset = null;
        state.endReached = state.appendAwaitingScroll = false;
    }

    private long forYouAway() {
        return Math.max(0, System.currentTimeMillis() - forYouViewedAt);
    }

    private void openForYou() {
        FeedState state = feeds[0];
        if (!canUseOfficialNews() || !state.cacheLoaded || state.refreshing || !hasMessageItems(state)) return;
        long away = forYouAway();
        if (away < FOR_YOU_NEW_POSTS_MS) return;
        if (away < FOR_YOU_START_OVER_MS) {
            loadForYouHead();
            return;
        }
        cancelForYouHead();
        if (state.request != null) state.request.cancel();
        clearFeedLoading(state);
        clearFeed(state);
        state.loaded = state.error = false;
        state.askNew = true;
        anchors[0] = null;
        if (state.list != null) {
            state.list.stopScroll();
            cancelPrefetches(state.list, true);
            state.list.adapter.update(false);
            state.list.layoutManager.scrollToPositionWithOffset(0, 0);
        }
        updateSearchField();
        updateNewPostsPill(0, false);
        updateInterestsButton(true);
        loadFeed(0, false);
    }

    private void cancelForYouHead() {
        checkForYouAfterLoad = false;
        FeedState state = feeds[0];
        if (state.openRequest != null) {
            state.openRequest.cancel();
            state.openRequest = null;
        }
    }

    private void loadForYouHead() {
        FeedState state = feeds[0];
        if (!canUseOfficialNews() || state.openRequest != null || state.refreshing
                || state.refreshPending || !hasMessageItems(state)) return;
        final long now = SystemClock.elapsedRealtime();
        if (lastForYouCheck != 0 && now - lastForYouCheck < FOR_YOU_NEW_POSTS_MS) return;
        if (state.loading) {
            checkForYouAfterLoad = true;
            return;
        }
        TLMethod_feed_getForYou request = new TLMethod_feed_getForYou();
        request.limit = PAGE_SIZE;
        request.refresh = true;
        state.openRequest = new FeedRead(this, response -> {
            state.openRequest = null;
            if (!canUseOfficialNews() || state.refreshing || state.refreshPending
                    || !(response instanceof TLGen_feed_ForYouFeed feed)) return;
            lastForYouCheck = SystemClock.elapsedRealtime();
            prependForYou(feed);
        });
        state.openRequest.send(request);
    }

    private void prependForYou(TLGen_feed_ForYouFeed feed) {
        final FeedState state = feeds[0];
        final boolean hadPosts = hasMessageItems(state);
        final Long recommendation = (feed.flags & 1) != 0 ? feed.recommendation_id : null;
        cachePeers(feed.users, feed.chats);
        int inserted = 0;
        int rank = 0;
        boolean changed = false;
        for (TLGen_FeedItem item : feed.items) {
            final ArrayList<TLRPC.Message> group;
            final TLRPC.Message main;
            if (item instanceof TLGen_FeedItem_feedItemMessage single) {
                group = null;
                main = single.message;
            } else if (item instanceof TLGen_FeedItem_feedItemMessageGroup album) {
                group = album.messages;
                main = pickGroupMessage(group);
            } else {
                continue;
            }
            if (main == null || main.peer_id == null) continue;
            attribute(state, group == null ? Collections.singletonList(main) : group,
                    new FeedTelemetry.Attribution(recommendation, ++rank, "preview"));
            final int before = state.items.size();
            changed |= addMessage(state, main, inserted);
            if (group != null) {
                for (TLRPC.Message part : group) {
                    if (part != main) changed |= addMessage(state, part, inserted + (state.items.size() - before));
                }
            }
            inserted += state.items.size() - before;
        }
        if (changed) {
            state.endReached = state.appendAwaitingScroll = false;
            finishPrepend(0, inserted, hadPosts);
        }
    }

    private void trackForYouOnView(boolean on) {
        if (on) {
            if (!canUseOfficialNews()) return;
            if (!forYouOnView) {
                forYouOnView = true;
                openForYou();
            }
            if (hasMessageItems(feeds[0])) {
                forYouViewedAt = System.currentTimeMillis();
                noteSeen();
            }
        } else if (forYouOnView) {
            forYouOnView = false;
            if (canUseOfficialNews()) saveForYouPlace();
        }
    }

    private void saveForYouPlace() {
        FeedList list = feeds[0].list;
        if (forYouViewedAt == 0 || !hasMessageItems(feeds[0]) || list == null || list.getChildCount() == 0) return;
        String key = null;
        int offset = 0;
        if (list.canScrollVertically(-1)) {
            int first = Integer.MAX_VALUE;
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                if (!(child instanceof FeedItemCell cell) || cell.getMessage() == null) continue;
                int position = list.getChildAdapterPosition(child);
                if (position < 0 || position >= first || child.getBottom() <= list.getPaddingTop()) continue;
                first = position;
                key = readKey(cell.getMessage().messageOwner);
                offset = list.layoutManager.getDecoratedTop(child) - list.getPaddingTop();
            }
            if (key == null) return;
        }
        MessagesController.getMainSettings(currentAccount).edit()
                .putLong(FOR_YOU_OWNER_KEY, newsNotificationOwner)
                .putLong(FOR_YOU_VIEWED_KEY, forYouViewedAt)
                .putString(FOR_YOU_POST_KEY, key).putInt(FOR_YOU_OFFSET_KEY, offset).apply();
    }

    private void restoreForYouPlace() {
        FeedList list = feeds[0].list;
        if (list == null || !canUseOfficialNews()) return;
        final android.content.SharedPreferences prefs = MessagesController.getMainSettings(currentAccount);
        if (prefs.getLong(FOR_YOU_OWNER_KEY, newsNotificationOwner) != newsNotificationOwner) return;
        String key = prefs.getString(FOR_YOU_POST_KEY, null);
        if (key == null) return;
        for (int i = 0; i < list.adapter.getItemCount(); i++) {
            UItem item = list.adapter.getItem(i);
            if (item != null && item.object instanceof MessageObject row && key.equals(readKey(row.messageOwner))) {
                list.layoutManager.scrollToPositionWithOffset(i, prefs.getInt(FOR_YOU_OFFSET_KEY, 0));
                break;
            }
        }
    }

    private void noteSeen() {
        final FeedState state = feeds[0];
        final FeedList list = state.list;
        if (list == null || !state.initialPagePresented || !list.isSelectedPage()) return;
        float alpha = list.prepareVisiblePosts();
        if (alpha <= 0f) return;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof FeedItemCell cell && list.isVisiblePost(cell, alpha)) {
                state.seen.add(readKey(cell.getMessage().messageOwner));
            }
        }
    }

    private void dropUnseenTail() {
        final FeedState state = feeds[0];
        if (!canUseOfficialNews()) return;
        refreshForYouOnReturn = false;
        cancelForYouHead();
        if (!state.cacheLoaded) return;
        if (state.refreshing || state.refreshPending) {
            state.askNew = state.refreshPending = true;
            return;
        }
        if (state.request != null) state.request.cancel();
        clearFeedLoading(state);
        if (!state.loaded) {
            loadFeed(0, false);
            return;
        }
        noteSeen();
        int last = state.items.size() - 1;
        while (last >= 0 && !(state.items.get(last) instanceof MessageObject row && state.seen.contains(readKey(row.messageOwner)))) last--;
        for (int i = state.items.size() - 1; i > last; i--) {
            Object item = state.items.remove(i);
            if (item instanceof MessageObject removed) forgetPost(state, removed);
        }
        state.endReached = state.error = state.appendAwaitingScroll = false;
        if (state.list != null) cancelPrefetches(state.list, true);
        updateInterestsButton(true);
        saveFeedCache(0);
        loadFeed(0, false);
    }

    private void maybeRefreshOnOpen(int page) {
        if (!canUseOfficialNews() || page != 0 && page != 1) return;
        FeedState state = feeds[page];
        if (!state.cacheLoaded) {
            state.wantsOpenRefresh = true;
            loadFeedCache(page);
            return;
        }
        if (!state.loaded || !hasMessageItems(state)) {
            state.wantsOpenRefresh = false;
            if (!state.loading && (!state.loaded || state.askNew && !state.error)) loadFeed(page, false);
            return;
        }
        state.wantsOpenRefresh = false;
        if (page == 0) {
            openForYou();
            return;
        }
        if (state.loading || state.openRequest != null) return;
        loadAddedOpenRefresh();
    }

    private void loadAddedOpenRefresh() {
        if (!canUseOfficialNews()) return;
        final int page = ADDED;
        FeedState state = feeds[page];
        if (state.openRequest != null || state.loading) return;
        TLMethod_feed_getFeed request = new TLMethod_feed_getFeed();
        request.limit = PAGE_SIZE;
        NewsSettings.Snapshot settingsRequest = NewsSettings.snapshot(currentAccount);
        state.openRequest = new FeedRead(this, response -> {
            if (!canUseOfficialNews()) {
                state.openRequest = null;
                return;
            }
            if (response instanceof TLGen_feed_FeedMessages) NewsSettings.apply(currentAccount, NewsSettings.settingsOf((TLGen_feed_FeedMessages) response), settingsRequest);
            state.openRequest = null;
            if (state.loading && state.refreshing) return;

            if (response instanceof TLGen_feed_FeedMessages_feedMessages) {
                TLGen_feed_FeedMessages_feedMessages feed = (TLGen_feed_FeedMessages_feedMessages) response;
                cachePeers(feed.users, feed.chats);
                reconcileAddedHead(state, feed);
                if (feed.read_max_position != null && isNewer(feed.read_max_position, state.readPosition)) {
                    state.readPosition = feed.read_max_position;
                    getMessagesStorage().updateNewsFeedRead(ADDED, state.readPosition);
                    updateNewPostsPill(ADDED, true);
                }
            } else {
                scheduleAddedHeadCheck();
            }
        });
        state.openRequest.send(request);
    }

    private TLRPC.Message newestHistoryPart(FeedState state, MessageObject row) {
        ArrayList<MessageObject> album = state.albums.get(row);
        if (album == null) return addedLivePosts.containsKey(feedMessageKey(row.messageOwner)) ? null : row.messageOwner;
        for (int i = album.size() - 1; i >= 0; i--) {
            TLRPC.Message part = album.get(i).messageOwner;
            if (!addedLivePosts.containsKey(feedMessageKey(part))) return part;
        }
        return null;
    }

    private boolean replaceKnownEdit(FeedState state, TLRPC.Message message) {
        if (message.edit_date <= 0) return false;
        int index = addedRowIndex(state, message);
        return index >= 0 && replaceFeedEdit(state, index, message);
    }

    private boolean replaceFeedEdit(FeedState state, int index, TLRPC.Message message) {
        MessageObject main = (MessageObject) state.items.get(index);
        if (main.messageOwner.grouped_id != message.grouped_id) return false;
        ArrayList<MessageObject> album = state.albums.get(main);
        if (album == null) {
            if (main.getId() != message.id || message.edit_date <= main.messageOwner.edit_date) return false;
            state.items.set(index, new MessageObject(currentAccount, message, false, false));
            return true;
        }
        for (int i = 0; i < album.size(); i++) {
            MessageObject old = album.get(i);
            if (old.getId() != message.id) continue;
            if (message.edit_date <= old.messageOwner.edit_date) return false;
            MessageObject replacement = new MessageObject(currentAccount, message, false, false);
            album.set(i, replacement);
            MessageObject next = old == main ? replacement : main;
            if (TextUtils.isEmpty(next.messageOwner.message)) {
                for (MessageObject part : album) {
                    if (!TextUtils.isEmpty(part.messageOwner.message)) {
                        next = part;
                        break;
                    }
                }
            }
            if (next != main) {
                state.albums.remove(main);
                state.items.set(index, next);
                state.albums.put(next, album);
            }
            return true;
        }
        return false;
    }

    private void reconcileAddedHead(FeedState state, TLGen_feed_FeedMessages_feedMessages feed) {
        TLRPC.Message localHead = null;
        for (Object item : state.items) {
            if (!(item instanceof MessageObject row)) continue;
            localHead = newestHistoryPart(state, row);
            if (localHead != null) break;
        }
        boolean overlaps = false, possiblyNewer = false, includesOlder = false;
        HashSet<String> keys = new HashSet<>();
        for (TLRPC.Message message : feed.messages) {
            if (!isAddedPost(message)) continue;
            String key = feedMessageKey(message);
            if (!keys.add(key)) continue;
            boolean known = state.messageKeys.contains(key);
            if (known && !addedLivePosts.containsKey(key)) overlaps = true;
            if (!overlaps && message.grouped_id != 0) {
                int row = addedRowIndex(state, message);
                overlaps = row >= 0 && newestHistoryPart(state, (MessageObject) state.items.get(row)) != null;
            }
            if (localHead != null) {
                int order = compareAddedDates(message, localHead);
                possiblyNewer |= !known && order >= 0;
                includesOlder |= order < 0;
            }
        }
        if (!overlaps && possiblyNewer && !includesOlder && keys.size() >= PAGE_SIZE) {
            pendingAddedHead = feed;
            if (isAtVisibleAddedTop() && !state.list.isComputingLayout()) consumeAddedHead();
            else updateNewPostsPill(ADDED, true);
            return;
        }
        pendingAddedHead = null;
        int insertIndex = 0, sizeBefore = state.items.size();
        boolean changed = false;
        for (TLRPC.Message message : feed.messages) {
            if (!isAddedPost(message)) continue;
            if (!overlaps && localHead != null && compareAddedDates(message, localHead) < 0) continue;
            String key = feedMessageKey(message);
            addedLivePosts.remove(key);
            int existing = state.messageKeys.contains(key) || message.grouped_id != 0 ? addedRowIndex(state, message) : -1;
            if (existing >= 0) {
                insertIndex = existing + 1;
                if (state.messageKeys.contains(key)) {
                    changed |= replaceFeedEdit(state, existing, message);
                } else if (addMessage(state, message, existing)) {
                    changed = true;
                    insertIndex = addedRowIndex(state, message) + 1;
                }
            } else {
                insertIndex = addedInsertionIndex(state, message, insertIndex);
                if (addMessage(state, message, insertIndex)) {
                    insertIndex++;
                    changed = true;
                }
            }
        }
        if (changed) finishPrepend(ADDED, state.items.size() - sizeBefore, sizeBefore > 0);
        else updateNewPostsPill(ADDED, true);
    }

    private GlassSourceColor whiteIslandSource;
    private BlurredBackgroundDrawableViewFactory whiteIslandFactory;

    private BlurredBackgroundDrawableViewFactory whiteIslandFactory() {
        if (whiteIslandFactory == null) {
            GlassSourceColor source = whiteIslandSource = saveInterestsBlurSource = new GlassSourceColor();
            source.setColor(getThemedColor(Theme.key_windowBackgroundWhite));
            whiteIslandFactory = new BlurredBackgroundDrawableViewFactory(source);
        }
        return whiteIslandFactory;
    }

    private android.graphics.drawable.Drawable newPostsPillBackground() {
        return Theme.createSimpleSelectorRoundRectDrawable(dp(19), getThemedColor(Theme.key_featuredStickers_addButton),
            Theme.multAlpha(getThemedColor(Theme.key_featuredStickers_buttonText), .18f));
    }

    private void createNewPostsPill(Context context, int page) {
        FeedState state = feeds[page];
        FrameLayout container = new FrameLayout(context);
        container.setClipChildren(false);
        container.setClipToPadding(false);

        ProfileActivity.Button2 pill = new NewPostsPill(context);
        BlurredBackgroundDrawable background = whiteIslandFactory().create(pill,
                new BlurredBackgroundColorProviderThemed(resourceProvider, Theme.key_windowBackgroundWhite));
        background.setPadding(dp(8));
        background.setRadius(dp(22));
        pill.setBackground(background);
        pill.setPadding(dp(11), dp(11), dp(11), dp(11));
        ScaleStateListAnimator.apply(pill, .02f, 1.2f);

        int labelColor = getThemedColor(Theme.key_featuredStickers_buttonText);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.HORIZONTAL);
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(dp(14), 0, dp(16), 0);
        content.setDuplicateParentStateEnabled(true);
        content.setBackground(newPostsPillBackground());

        ImageView arrow = new ImageView(context);
        arrow.setImageResource(R.drawable.news_arrow_up);
        arrow.setColorFilter(new PorterDuffColorFilter(labelColor, PorterDuff.Mode.SRC_IN));
        content.addView(arrow, LayoutHelper.createLinear(16, 16, Gravity.CENTER_VERTICAL));

        TextView text = new TextView(context);
        text.setTextSize(14);
        text.setTypeface(AndroidUtilities.bold());
        text.setSingleLine(true);
        text.setTextColor(labelColor);
        text.setText(getString(R.string.NewsNewPosts));
        content.addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 5, 0, 0, 0));

        pill.addView(content, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        pill.setOnClickListener(v -> onNewPostsPillClick(page));
        pill.setVisibility(View.INVISIBLE);
        pill.setAlpha(0f);

        container.addView(pill, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        state.newPostsPillContainer = container;
        state.newPostsPill = pill;
        state.newPostsContent = content;
        state.newPostsArrow = arrow;
        state.newPostsText = text;
        state.newPostsPillVisible = false;
    }

    private static class NewPostsPill extends ProfileActivity.Button2 implements ItemOptions.ScrimOccluder {
        private final Path occlusion = new Path();
        private final android.graphics.Matrix occlusionMatrix = new android.graphics.Matrix();

        NewPostsPill(Context context) {
            super(context);
        }

        @Override
        public void getScrimOcclusions(Utilities.Callback<Path> shapes) {
            if (getAlpha() <= 0 || !(getBackground() instanceof BlurredBackgroundDrawable)) return;
            occlusionMatrix.setScale(getScaleX(), getScaleY());
            ((BlurredBackgroundDrawable) getBackground()).getPath().transform(occlusionMatrix, occlusion);
            shapes.run(occlusion);
        }
    }

    private int getNotificationBottom(int page) {
        if (newsNotificationReservation <= 0) return 0;
        int offset = page != SEARCH && pager != null ? Math.round(pager.getY()) : 0;
        int covered = notificationInlinePanel == null ? newsNotificationReservation
                : Math.max(newsNotificationReservation, (int) Math.ceil(notificationInlinePanel.getAnimatedHeightWithPadding()));
        return getNewsNotificationTop() + covered - offset;
    }

    private float getNewPostsPillTop(int page) {
        float collapse = presentedSearchCollapse(page);
        float searchBottom = getSearchFieldTop() + dp(DialogsActivity.SEARCH_FIELD_HEIGHT) - dp(4) - collapse;
        return Math.max(Math.max(getHeaderHeight(), searchBottom), getNotificationBottom(page));
    }

    private void updateNewPostsPillPosition(int page) {
        if (page != 0 && page != 1) return;
        FeedState state = feeds[page];
        if (state.newPostsPillContainer == null) return;
        float top = getNewPostsPillTop(page) - dp(4);
        if (state.newPostsPillContainer.getTranslationY() == top) return;
        state.newPostsPillContainer.setTranslationY(top);
        if (page == 0 && state.unseenHeadRows > 0) updateNewPostsPill(page, true);
    }

    private int findFirstVisibleAdapterPosition(int page, boolean wholeRow) {
        FeedState state = feeds[page];
        if (state.list == null || state.list.getChildCount() == 0) return -1;
        int viewportTop = Math.round(getNewPostsPillTop(page));
        int viewportBottom = state.list.getHeight() - state.list.getPaddingBottom();
        int first = -1;
        for (int i = 0; i < state.list.getChildCount(); i++) {
            View child = state.list.getChildAt(i);
            int pos = state.list.getChildAdapterPosition(child);
            if (pos < 0) continue;
            float top = child.getY(), bottom = top + child.getHeight();
            if (top >= viewportBottom || bottom <= viewportTop + dp(1)) continue;
            if (wholeRow && (top < viewportTop - dp(1) || pos != 0 && bottom > viewportBottom + dp(1))) continue;
            if (first < 0 || pos < first) first = pos;
        }
        return first;
    }

    private void clearNewPosts(FeedState state) {
        state.unseenPosts.clear();
        state.unseenHeadRows = 0;
        state.firstUnseenPost = -1;
    }

    private void indexNewPosts(FeedState state, List<UItem> items) {
        state.unseenHeadRows = 0;
        state.firstUnseenPost = -1;
        if (state.unseenPosts.isEmpty()) return;
        HashSet<String> retained = new HashSet<>();
        for (int i = 0; i < items.size() && retained.size() < state.unseenPosts.size(); i++) {
            if (!(items.get(i).object instanceof MessageObject post)) continue;
            String key = readKey(post.messageOwner);
            if (!state.unseenPosts.contains(key)) continue;
            retained.add(key);
            if (state.firstUnseenPost < 0) state.firstUnseenPost = i;
            state.unseenHeadRows = i + 1;
        }
        state.unseenPosts.retainAll(retained);
    }

    private void acknowledgeVisibleRows(FeedState state, int firstWhole) {
        if (firstWhole < 0 || firstWhole >= state.unseenHeadRows) return;
        if (state == feeds[0]) {
            if (firstWhole <= state.firstUnseenPost) {
                clearNewPosts(state);
                return;
            }
            for (int i = firstWhole; i < state.unseenHeadRows; i++) {
                UItem item = state.list.adapter.getItem(i);
                if (item != null && item.object instanceof MessageObject post) {
                    state.unseenPosts.remove(readKey(post.messageOwner));
                }
            }
        }
        state.unseenHeadRows = firstWhole;
    }

    private boolean hasNewPostAbove(FeedState state, int firstVisible) {
        return state.firstUnseenPost >= 0 && state.firstUnseenPost < firstVisible && !state.unseenPosts.isEmpty();
    }

    private int countPostRows(FeedState state, int end) {
        int count = 0;
        for (int i = 0; i < end; i++) {
            UItem item = state.list.adapter.getItem(i);
            if (item != null && item.object instanceof MessageObject) count++;
        }
        return count;
    }

    private int countAddedUnreadAbove(FeedState state, int end) {
        if (state.readPosition == null) return 0;
        if (state.countedReadPosition != state.readPosition || end < state.unreadPrefixEnd - end) {
            state.unreadPrefixEnd = state.unreadPrefixCount = 0;
            state.countedReadPosition = state.readPosition;
        }
        int start = Math.min(end, state.unreadPrefixEnd);
        int limit = Math.max(end, state.unreadPrefixEnd);
        int delta = 0;
        for (int i = start; i < limit; i++) {
            UItem item = state.list.adapter.getItem(i);
            if (item == null || !(item.object instanceof MessageObject)) continue;
            TLRPC.Message msg = newestAddedPart(state, (MessageObject) item.object);
            if (isNewer(msg.date, msg.peer_id, msg.id, state.readPosition)) delta++;
        }
        state.unreadPrefixCount += end >= state.unreadPrefixEnd ? delta : -delta;
        state.unreadPrefixEnd = end;
        return state.unreadPrefixCount;
    }

    private void updateNewPostsPill(int page, boolean animated) {
        if (page != 0 && page != 1) return;
        FeedState state = feeds[page];
        int first = -1;
        if (!searching && (state.unseenHeadRows > 0 || page == ADDED && state.readPosition != null)) {
            boolean ready = state.list != null && state.list.isSelectedPage() && !state.list.hasPendingAdapterUpdates()
                    && (page != ADDED || !state.list.isLayoutRequested() && state.initialPagePresented && canPrefetch(state.list));
            if (!ready || page == 0 && state.list.getChildCount() == 0) {
                if (page == 0) return;
            } else if (!state.list.canScrollVertically(-1)) {
                if (page != ADDED || isAtVisibleAddedTop()) clearNewPosts(state);
            } else {
                if (state.unseenHeadRows > 0) {
                    acknowledgeVisibleRows(state, findFirstVisibleAdapterPosition(page, true));
                }
                if ((page == 0 && state.unseenHeadRows > 0) || (page == ADDED && state.readPosition != null)) {
                    first = findFirstVisibleAdapterPosition(page, false);
                }
            }
        }
        if (page == ADDED) scheduleAddedHeadCheck();
        if (state.newPostsPill == null) return;
        String title = null;
        if (!searching) {
            if (page == ADDED && pendingAddedHead != null || page == 0 && hasNewPostAbove(state, first)) {
                title = getString(R.string.NewsNewPosts);
            } else if (page == ADDED && state.list != null) {
                int count = state.readPosition == null ? countPostRows(state, state.unseenHeadRows)
                        : countAddedUnreadAbove(state, Math.max(0, first));
                if (count > 0) title = LocaleController.formatString(R.string.NewsNewPostsCount, count);
            }
        }
        boolean visible = title != null;
        if (visible) {
            if (state.newPostsText != null && !TextUtils.equals(state.newPostsText.getText(), title)) {
                state.newPostsText.setText(title);
                View pill = state.newPostsPill;
                if (pill.isInLayout()) pill.post(pill::requestLayout);
            }
            state.newPostsPill.setContentDescription(title);
        }
        if (state.newPostsPillVisible == null || state.newPostsPillVisible != visible) {
            state.newPostsPillVisible = visible;
            state.newPostsPill.setEnabled(visible);
            state.newPostsPill.setClickable(visible);
            state.newPostsPill.animate().cancel();
            if (animated && (page != 0 || rowAnimationsEnabled())) {
                if (visible) {
                    if (state.newPostsPill.getVisibility() != View.VISIBLE) {
                        state.newPostsPill.setAlpha(0f);
                        state.newPostsPill.setScaleX(.7f);
                        state.newPostsPill.setScaleY(.7f);
                        state.newPostsPill.setTranslationY(-dp(10));
                    }
                    state.newPostsPill.setVisibility(View.VISIBLE);
                    state.newPostsPill.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0)
                            .setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT).withEndAction(null).start();
                } else {
                    state.newPostsPill.animate().alpha(0f).scaleX(.7f).scaleY(.7f).translationY(-dp(10))
                            .setDuration(320).setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT)
                            .withEndAction(() -> state.newPostsPill.setVisibility(View.INVISIBLE)).start();
                }
            } else {
                state.newPostsPill.setAlpha(visible ? 1f : 0f);
                state.newPostsPill.setScaleX(visible ? 1f : .7f);
                state.newPostsPill.setScaleY(visible ? 1f : .7f);
                state.newPostsPill.setTranslationY(visible ? 0 : -dp(10));
                state.newPostsPill.setVisibility(visible ? View.VISIBLE : View.INVISIBLE);
            }
        }
    }

    private void onNewPostsPillClick(int page) {
        if (!canUseOfficialNews()) return;
        if (page != 0 && page != 1) return;
        FeedState state = feeds[page];
        if (page == ADDED && pendingAddedHead != null) {
            consumeAddedHead();
            return;
        }
        clearNewPosts(state);
        updateNewPostsPill(page, true);
        if (page == 0 && state.list != null && !rowAnimationsEnabled()) {
            state.list.layoutManager.scrollToPositionWithOffset(0, 0);
        } else {
            scrollToTopOfPage(page);
        }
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
