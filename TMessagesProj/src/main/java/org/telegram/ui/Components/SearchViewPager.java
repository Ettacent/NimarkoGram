/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import org.telegram.tgnet.TLRPC;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.PremiumPreviewFragment.applyNewSpan;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.AnimatedVectorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.OneShotPreDrawListener;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.MenuDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Adapters.DialogsSearchAdapter;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Cells.ContextLinkCell;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Cells.HashtagSearchCell;
import org.telegram.ui.Cells.ProfileSearchCell;
import org.telegram.ui.Cells.SharedAudioCell;
import org.telegram.ui.Cells.SharedDocumentCell;
import org.telegram.ui.Cells.SharedLinkCell;
import org.telegram.ui.Cells.SharedPhotoVideoCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Premium.PremiumFeatureBottomSheet;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.capture.IBlur3Capture;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.FilteredSearchView;
import org.telegram.ui.PremiumPreviewFragment;
import org.telegram.ui.ReportBottomSheet;
import org.telegram.ui.SearchAdsInfoBottomSheet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import java.util.WeakHashMap;

public class SearchViewPager extends ViewPagerFixed implements FilteredSearchView.UiCallback, NotificationCenter.NotificationCenterDelegate, IBlur3Capture {

    protected final ViewPagerAdapter viewPagerAdapter;
    public FrameLayout searchContainer;
    public final @NonNull RecyclerListView searchListView;
    public StickerEmptyView emptyView;
    private DefaultItemAnimator itemAnimator;
    public DialogsSearchAdapter dialogsSearchAdapter;
    private LinearLayoutManager searchLayoutManager;
    private static final int MAX_ANIMATED_SEARCH_ROWS = 64;
    private static final int MAX_SEARCH_SNAPSHOT_ROWS = 2048;
    private static final long SEARCH_EMPTY_REVEAL_DELAY_MS = 110;
    private ArrayList<SearchRow> searchRows;
    private boolean dispatchingSearchDiff;
    private boolean searchRefreshPosted;
    private boolean searchRefreshPending;
    private boolean pendingHiddenChannels;
    private int pendingSearchPage = -1;
    private int pendingSearchFilter;
    private OneShotPreDrawListener pendingPageLayout;
    private final Runnable requestSearchPage = this::loadVisibleSearchPage;
    private final Runnable searchRefreshRunnable = () -> {
        if (!searchRefreshPosted) {
            return;
        }
        searchRefreshPosted = false;
        if (this.attached && searchRefreshPending) {
            dialogsSearchAdapter.notifyDataSetChanged();
        }
    };
    private ViewTreeObserver.OnPreDrawListener searchResultsEnterListener;
    private boolean searchResultsEntering;
    private boolean searchEmptyRevealReady = true;
    private Runnable searchEmptyRevealRunnable;
    private OneShotPreDrawListener searchEmptyRevealLayout;
    private int searchEmptyRevealGeneration;
    private boolean attached;

    private DefaultItemAnimator channelsItemAnimator;
    public FrameLayout channelsSearchContainer;
    public StickerEmptyView channelsEmptyView;
    private LinearLayoutManager channelsSearchLayoutManager;
    public final @NonNull RecyclerListView channelsSearchListView;
    public DialogsChannelsAdapter channelsSearchAdapter;

    private DefaultItemAnimator botsItemAnimator;
    public FrameLayout botsSearchContainer;
    public StickerEmptyView botsEmptyView;
    private LinearLayoutManager botsSearchLayoutManager;
    public final @NonNull RecyclerListView botsSearchListView;
    public DialogsBotsAdapter botsSearchAdapter;

    public boolean postsAreNew;
    public final @NonNull PostsSearchContainer postsSearchContainer;

    public boolean expandedPublicPosts = false;
    private DefaultItemAnimator hashtagItemAnimator;
    public FrameLayout hashtagSearchContainer;
    public StickerEmptyView hashtagEmptyView;
    private LinearLayoutManager hashtagSearchLayoutManager;
    public final @NonNull RecyclerListView hashtagSearchListView;
    public HashtagsSearchAdapter hashtagSearchAdapter;

    private @Nullable ImageView actionModeCloseView;
    private NumberTextView selectedMessagesCountTextView;
    private boolean isActionModeShowed;
    private HashMap<FilteredSearchView.MessageHashId, MessageObject> selectedFiles = new HashMap<>();

    private ArrayList<FiltersView.MediaFilterData> currentSearchFilters = new ArrayList<>();

    private final static String actionModeTag = "search_view_pager";

    public final static int gotoItemId = 200;
    public final static int forwardItemId = 201;
    public final static int deleteItemId = 202;
    public final static int speedItemId = 203;

    private ActionBarMenuItem speedItem;
    private ActionBarMenuItem gotoItem;
    private ActionBarMenuItem forwardItem;
    private ActionBarMenuItem deleteItem;

    private ActionBarMenu actionMode;

    private SearchDownloadsContainer downloadsContainer;

    int currentAccount = UserConfig.selectedAccount;

    private int positionedSearchGeneration;
    DialogsActivity parent;

    String lastSearchString;
    private boolean dialogsSearchDirty;
    private FilteredSearchView.Delegate filteredSearchViewDelegate;
    private FilteredSearchView noMediaFiltersSearchView;
    private int keyboardSize;

    private boolean showOnlyDialogsAdapter;
    protected boolean includeDownloads() {
        return true;
    }

    ChatPreviewDelegate chatPreviewDelegate;

    private final int folderId;
    private final long communityId;

    public SearchViewPager(Context context, DialogsActivity fragment, int type, int initialDialogsType, int folderId, long communityId, ChatPreviewDelegate chatPreviewDelegate) {
        super(context);
        this.folderId = folderId;
        this.communityId = communityId;
        parent = fragment;
        this.chatPreviewDelegate = chatPreviewDelegate;

        itemAnimator = new DefaultItemAnimator() {
            private boolean replacingSearchSections;
            private final HashSet<RecyclerView.ViewHolder> fadingMoves = new HashSet<>();

            @Override
            public void runPendingAnimations() {
                replacingSearchSections = hasSectionRows(mPendingRemovals)
                        || (!mPendingRemovals.isEmpty() && hasSectionRows(mPendingAdditions));
                long removeDuration = getRemoveDuration();
                setDelayAnimations(false);
                if (replacingSearchSections) setRemoveDuration(110);
                try {
                    super.runPendingAnimations();
                } finally {
                    setRemoveDuration(removeDuration);
                    setDelayAnimations(false);
                    replacingSearchSections = false;
                }
            }

            private boolean hasSectionRows(ArrayList<RecyclerView.ViewHolder> holders) {
                for (RecyclerView.ViewHolder holder : holders) {
                    int type = holder.getItemViewType();
                    if (type == DialogsSearchAdapter.VIEW_TYPE_CATEGORY_LIST
                            || type == DialogsSearchAdapter.VIEW_TYPE_GRAY_SECTION) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            protected long getAddAnimationDelay(long removeDuration, long moveDuration, long changeDuration) {
                return 0;
            }

            @Override
            public boolean animateRemove(RecyclerView.ViewHolder holder, ItemHolderInfo info) {
                boolean wasAppearing = isAppearing(holder);
                float alpha = holder.itemView.getAlpha();
                boolean queued = super.animateRemove(holder, info);
                if (queued && wasAppearing) holder.itemView.setAlpha(alpha);
                return queued;
            }

            private boolean isAppearing(RecyclerView.ViewHolder holder) {
                return mPendingAdditions.contains(holder) || mAddAnimations.contains(holder) || fadingMoves.contains(holder);
            }

            @Override
            public boolean animateAdd(RecyclerView.ViewHolder holder) {
                boolean wasLeaving = mPendingRemovals.contains(holder) || mRemoveAnimations.contains(holder);
                float alpha = holder.itemView.getAlpha();
                boolean queued = super.animateAdd(holder);
                if (queued && wasLeaving) holder.itemView.setAlpha(alpha);
                return queued;
            }

            @Override
            public boolean animateMove(RecyclerView.ViewHolder holder, ItemHolderInfo info, int fromX, int fromY, int toX, int toY) {
                boolean wasAppearing = isAppearing(holder);
                if (wasAppearing && !fadingMoves.contains(holder) &&
                        fromX + (int) holder.itemView.getTranslationX() == toX && fromY + (int) holder.itemView.getTranslationY() == toY) {
                    dispatchMoveFinished(holder);
                    return false;
                }
                float alpha = holder.itemView.getAlpha();
                boolean queued = super.animateMove(holder, info, fromX, fromY, toX, toY);
                if (queued && wasAppearing && alpha < 1f) {
                    holder.itemView.setAlpha(alpha);
                    fadingMoves.add(holder);
                }
                return queued;
            }

            @Override
            protected void beforeAnimateMoveImpl(RecyclerView.ViewHolder holder) {
                if (fadingMoves.contains(holder)) holder.itemView.animate().alpha(1f);
            }

            @Override
            public void onMoveFinished(RecyclerView.ViewHolder holder) {
                if (fadingMoves.remove(holder)) holder.itemView.setAlpha(1f);
                super.onMoveFinished(holder);
            }

            @Override
            public void endAnimations() {
                for (RecyclerView.ViewHolder holder : mPendingRemovals) holder.itemView.setAlpha(1f);
                super.endAnimations();
                if (!isRunning()) dispatchAnimationsFinished();
            }

            @Override
            public boolean animateChange(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder,
                    ItemHolderInfo info, int fromX, int fromY, int toX, int toY) {
                if (oldHolder == newHolder && fromX == toX && fromY == toY) {
                    dispatchChangeFinished(oldHolder, true);
                    return false;
                }
                return super.animateChange(oldHolder, newHolder, info, fromX, fromY, toX, toY);
            }
        };
        itemAnimator.setAddDuration(150);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setMoveDuration(200);
        itemAnimator.setChangeDuration(0);
        itemAnimator.setRemoveDuration(180);
        itemAnimator.setSupportsChangeAnimations(false);
        itemAnimator.setMoveInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setTranslationInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);

        dialogsSearchAdapter = new DialogsSearchAdapter(context, fragment, type, initialDialogsType, itemAnimator, fragment.getAllowGlobalSearch(), null) {
            @Override
            protected RecyclerView searchResultsList() {
                return searchListView;
            }

            @Override
            public void notifyDataSetChanged() {
                if (searchListView != null && searchListView.isComputingLayout()) {
                    searchRows = null;
                    searchRefreshPending = true;
                    if (attached && !searchRefreshPosted) {
                        searchRefreshPosted = true;
                        searchListView.postOnAnimation(searchRefreshRunnable);
                    }
                    return;
                }
                cancelPostedSearchRefresh();
                searchRefreshPending = false;
                cancelPendingSearchResultsEntrance();
                int itemCount = getCurrentItemCount();
                ArrayList<SearchRow> nextRows = snapshotSearchRows(this);
                ArrayList<SearchRow> previousRows = searchRows;
                final int generation = getSearchGeneration();
                final boolean headChanged = previousRows == null || nextRows == null || previousRows.isEmpty() ||
                        nextRows.isEmpty() || !previousRows.get(0).key.equals(nextRows.get(0).key);
                final boolean anchorStart = shouldAnchorSearchStart(generation, headChanged);
                if (searchListView != null && searchListView.isAttachedToWindow()
                        && SharedConfig.animationsEnabled() && previousRows != null
                        && !previousRows.isEmpty() && nextRows != null && nextRows.isEmpty()) {
                    deferSearchEmptyReveal();
                } else if (nextRows == null || !nextRows.isEmpty()) {
                    cancelSearchEmptyReveal();
                }
                if (canAnimateSearchRows() && canDispatchSearchDiff(searchListView, this)
                        && SharedConfig.animationsEnabled() && previousRows != null && nextRows != null) {
                    dispatchingSearchDiff = true;
                    try {
                        if (previousRows.isEmpty()) {
                            if (!nextRows.isEmpty()) {
                                notifyItemRangeInserted(0, nextRows.size());
                            }
                        } else if (nextRows.isEmpty()) {
                            notifyItemRangeRemoved(0, previousRows.size());
                        } else if (sameSearchRows(previousRows, nextRows)) {
                            notifyItemRangeChanged(0, nextRows.size());
                        } else {
                            DiffUtil.calculateDiff(new DiffUtil.Callback() {
                                @Override
                                public int getOldListSize() {
                                    return previousRows.size();
                                }

                                @Override
                                public int getNewListSize() {
                                    return nextRows.size();
                                }

                                @Override
                                public boolean areItemsTheSame(int oldPosition, int newPosition) {
                                    return previousRows.get(oldPosition).key.equals(nextRows.get(newPosition).key);
                                }

                                @Override
                                public boolean areContentsTheSame(int oldPosition, int newPosition) {
                                    return false;
                                }
                            }, previousRows.size() + nextRows.size() <= 512).dispatchUpdatesTo(this);
                        }
                    } finally {
                        dispatchingSearchDiff = false;
                    }
                } else {
                    super.notifyDataSetChanged();
                    if (previousRows != null && previousRows.isEmpty()
                            && nextRows != null && !nextRows.isEmpty()) {
                        scheduleSearchResultsEntrance();
                    }
                }
                searchRows = nextRows;
                if (anchorStart && generation == getSearchGeneration() && getItemCount() > 0) anchorSearchStart(generation);
                if (getItemCount() == 0 && itemCount != 0 && !isSearching()) {
                    emptyView.showProgress(false, false);
                }
            }

            @Override
            protected void openPublicPosts() {
                hashtagSearchAdapter.setInitialData(dialogsSearchAdapter.publicPostsHashtag, dialogsSearchAdapter.publicPosts, dialogsSearchAdapter.publicPostsLastRate, dialogsSearchAdapter.publicPostsTotalCount);
                expandedPublicPosts = true;
                hashtagSearchLayoutManager.scrollToPositionWithOffset(0, 0);
                updateTabs();
                if (tabsView != null && tabsView.getCurrentTabId() != 1) {
                    tabsView.scrollToTab(1, 1);
                }
                hashtagSearchAdapter.search(lastSearchString);
            }

            @Override
            protected void openBotApp(TLGen_User bot) {
                if (bot == null) return;
                if (parent instanceof DialogsActivity) {
                    ((DialogsActivity) parent).closeSearching();
                }
                MessagesController.getInstance(currentAccount).openApp(bot, 0);
                putRecentSearch(bot.id, bot);
            }

            @Override
            protected void openSponsoredOptions(ProfileSearchCell cell, TLGen_SponsoredPeer sponsoredPeer) {
                AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
                final ItemOptions o = ItemOptions.makeOptions(fragment, cell, true);
                if (!TextUtils.isEmpty(sponsoredPeer.sponsor_info) || !TextUtils.isEmpty(sponsoredPeer.additional_info)) {
                    final ItemOptions oi = o.makeSwipeback()
                        .add(R.drawable.ic_ab_back, getString(R.string.Back), () -> o.closeSwipeback())
                        .addGap();
                    if (!TextUtils.isEmpty(sponsoredPeer.sponsor_info)) {
                        oi.addText(sponsoredPeer.sponsor_info, 13);
                    }
                    if (!TextUtils.isEmpty(sponsoredPeer.additional_info)) {
                        if (!TextUtils.isEmpty(sponsoredPeer.sponsor_info)) {
                            oi.addGap();
                        }
                        oi.addText(sponsoredPeer.additional_info, 13);
                    }
                    o.add(R.drawable.msg_channel, getString(R.string.SponsoredMessageSponsorReportable), () -> {
                        o.openSwipeback(oi);
                    });
                }
                o
                    .add(R.drawable.msg_info, getString(R.string.AboutRevenueSharingAds), () -> {
                        fragment.showDialog(new SearchAdsInfoBottomSheet(context, fragment.getResourceProvider(), () -> {
                            removeAllAds();
                            BulletinFactory.of(fragment)
                                .createAdReportedBulletin(LocaleController.getString(R.string.AdHidden))
                                .show();
                        }));
                        o.dismiss();
                    })
                    .add(R.drawable.msg_block2, getString(R.string.ReportAd), () -> {
                        ReportBottomSheet.openSponsoredPeer(fragment, sponsoredPeer.random_id, fragment.getResourceProvider(), () -> {
                            removeAd(sponsoredPeer);
                        });
                        o.dismiss();
                    })
                    .addGap()
                    .add(R.drawable.msg_cancel, getString(R.string.RemoveAds), () -> {
                        if (UserConfig.getInstance(currentAccount).isPremium()) {
                            fragment.getMessagesController().disableAds(true);
                            removeAllAds();
                            BulletinFactory.of(fragment)
                                .createAdReportedBulletin(LocaleController.getString(R.string.AdHidden))
                                .show();
                        } else {
                            new PremiumFeatureBottomSheet(fragment, PremiumPreviewFragment.PREMIUM_FEATURE_ADS, true).show();
                        }
                        o.dismiss();
                    })
                    .setGravity(LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT)
                    .setOnTopOfScrim()
                    .setDrawScrim(false)
                    .show();
            }
        };
        dialogsSearchAdapter.registerAdapterDataObserver(new RecyclerView.AdapterDataObserver() {
            private void invalidateSnapshot() {
                if (!dispatchingSearchDiff) {
                    cancelSearchResultsEntrance();
                    searchRows = null;
                }
            }

            @Override
            public void onItemRangeChanged(int positionStart, int itemCount, @Nullable Object payload) {
                invalidateSnapshot();
            }

            @Override
            public void onItemRangeInserted(int positionStart, int itemCount) {
                invalidateSnapshot();
            }

            @Override
            public void onItemRangeRemoved(int positionStart, int itemCount) {
                invalidateSnapshot();
            }

            @Override
            public void onItemRangeMoved(int fromPosition, int toPosition, int itemCount) {
                invalidateSnapshot();
            }
        });
        if (initialDialogsType == DialogsActivity.DIALOGS_TYPE_BOT_REQUEST_PEER) {
            ArrayList<TLGen_Dialog> dialogs = fragment.getDialogsArray(currentAccount, initialDialogsType, folderId, true);
            ArrayList<Long> dialogIds = new ArrayList<>();
            for (int i = 0; i < dialogs.size(); ++i) {
                dialogIds.add(dialogs.get(i).id);
            }
            dialogsSearchAdapter.setFilterDialogIds(dialogIds);
        }

        searchListView = new RecyclerListView(context) {
            @Override
            protected void onDetachedFromWindow() {
                cancelSearchPage();
                super.onDetachedFromWindow();
            }

            @Override
            public boolean emptyViewIsVisible() {
                return searchEmptyRevealReady && (noMediaFiltersSearchView == null || noMediaFiltersSearchView.getTag() == null)
                        && super.emptyViewIsVisible();
            }
        };
        searchListView.setItemAnimator(itemAnimator);
        searchListView.setPivotY(0);
        searchListView.setClipToPadding(false);
        searchListView.setAdapter(dialogsSearchAdapter);
        searchListView.setVerticalScrollBarEnabled(true);
        searchListView.setInstantClick(true);
        searchListView.setVerticalScrollbarPosition(LocaleController.isRTL ? RecyclerListView.SCROLLBAR_POSITION_LEFT : RecyclerListView.SCROLLBAR_POSITION_RIGHT);
        searchListView.setLayoutManager(searchLayoutManager = new SearchLayoutManager(context));
        searchListView.setRoundedPressFeedback(true);
        searchListView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
        searchListView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    positionedSearchGeneration = dialogsSearchAdapter.getSearchGeneration();
                    AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
                }
            }

            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (shouldLoadSearchPage() && !isCurrentSearchPageRequest()) {
                    cancelSearchPage();
                    pendingSearchPage = dialogsSearchAdapter.getSearchGeneration();
                    pendingSearchFilter = dialogsSearchAdapter.getFilterRevision();
                    searchListView.postOnAnimation(requestSearchPage);
                }
                onPageScrolled(dx, dy);
            }
        });
        searchListView.addEdgeEffectListener(this::invalidateBlur);

        noMediaFiltersSearchView = new FilteredSearchView(parent);
        noMediaFiltersSearchView.recyclerListView.setClipToPadding(false);
        noMediaFiltersSearchView.recyclerListView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                onPageScrolled(dx, dy);
            }
        });
        noMediaFiltersSearchView.recyclerListView.addEdgeEffectListener(this::invalidateBlur);
        noMediaFiltersSearchView.setUiCallback(SearchViewPager.this);
        noMediaFiltersSearchView.setVisibility(View.GONE);
        noMediaFiltersSearchView.setChatPreviewDelegate(chatPreviewDelegate);

        FlickerLoadingView loadingView = new FlickerLoadingView(context);
        loadingView.setViewType(1);
        emptyView = new StickerEmptyView(context, loadingView, StickerEmptyView.STICKER_TYPE_SEARCH);
        emptyView.title.setText(getString(R.string.NoResult));
        emptyView.subtitle.setVisibility(View.GONE);
        emptyView.setVisibility(View.GONE);
        emptyView.addView(loadingView, 0);
        emptyView.showProgress(true, false);

        searchContainer = new FrameLayout(context);
        searchContainer.addView(emptyView);
        searchContainer.addView(searchListView);
        searchContainer.addView(noMediaFiltersSearchView);
        searchListView.setEmptyView(emptyView);

        channelsSearchContainer = new FrameLayout(context);

        channelsItemAnimator = new DefaultItemAnimator() {
            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                invalidate();
            }
        };
        channelsItemAnimator.setSupportsChangeAnimations(false);
        channelsItemAnimator.setDelayAnimations(false);
        channelsItemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        channelsItemAnimator.setDurations(350);

        channelsSearchListView = new RecyclerListView(context);
        channelsSearchListView.setRoundedPressFeedback(true);
        channelsSearchListView.setItemAnimator(channelsItemAnimator);
        channelsSearchListView.setPivotY(0);
        channelsSearchListView.setVerticalScrollBarEnabled(true);
        channelsSearchListView.setInstantClick(true);
        channelsSearchListView.setVerticalScrollbarPosition(LocaleController.isRTL ? RecyclerListView.SCROLLBAR_POSITION_LEFT : RecyclerListView.SCROLLBAR_POSITION_RIGHT);
        channelsSearchListView.setLayoutManager(channelsSearchLayoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        channelsSearchListView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
        channelsSearchListView.setClipToPadding(false);

        loadingView = new FlickerLoadingView(context);
        loadingView.setViewType(1);
        channelsEmptyView = new StickerEmptyView(context, loadingView, StickerEmptyView.STICKER_TYPE_SEARCH);
        channelsEmptyView.title.setText(getString(R.string.NoResult));
        channelsEmptyView.subtitle.setVisibility(View.GONE);
        channelsEmptyView.setVisibility(View.GONE);
        channelsEmptyView.addView(loadingView, 0);
        channelsEmptyView.showProgress(true, false);
        channelsSearchContainer.addView(channelsEmptyView);
        channelsSearchContainer.addView(channelsSearchListView);
        channelsSearchListView.setEmptyView(channelsEmptyView);
        channelsSearchListView.setAdapter(channelsSearchAdapter = new DialogsChannelsAdapter(channelsSearchListView, context, currentAccount, folderId, null) {
            @Override
            public void update(boolean animated) {
                super.update(animated);
                channelsEmptyView.showProgress(loadingMessages || loadingChannels || getItemCount() > 0, animated);
                if (TextUtils.isEmpty(query)) {
                    channelsEmptyView.title.setText(getString(R.string.NoChannelsTitle));
                    channelsEmptyView.subtitle.setVisibility(View.VISIBLE);
                    channelsEmptyView.subtitle.setText(getString(R.string.NoChannelsMessage));
                } else {
                    channelsEmptyView.title.setText(getString(R.string.NoResult));
                    channelsEmptyView.subtitle.setVisibility(View.GONE);
                }
            }

            @Override
            protected boolean canStartSearch() {
                if (channelsSearchContainer.isShown() && getWindowVisibility() == VISIBLE) return true;
                pendingHiddenChannels = true;
                return false;
            }

            @Override
            protected void hideKeyboard() {
                AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
            }
        });
        channelsSearchListView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
                }
            }
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                channelsSearchAdapter.checkBottom();
                onPageScrolled(dx, dy);
            }
        });
        channelsSearchListView.addEdgeEffectListener(this::invalidateBlur);


        botsSearchContainer = new FrameLayout(context);

        botsItemAnimator = new DefaultItemAnimator() {
            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                invalidate();
            }
        };
        botsItemAnimator.setSupportsChangeAnimations(false);
        botsItemAnimator.setDelayAnimations(false);
        botsItemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        botsItemAnimator.setDurations(350);

        botsSearchListView = new RecyclerListView(context);
        botsSearchListView.setRoundedPressFeedback(true);
        botsSearchListView.setItemAnimator(botsItemAnimator);
        botsSearchListView.setPivotY(0);
        botsSearchListView.setClipToPadding(false);
        botsSearchListView.setVerticalScrollBarEnabled(true);
        botsSearchListView.setInstantClick(true);
        botsSearchListView.setVerticalScrollbarPosition(LocaleController.isRTL ? RecyclerListView.SCROLLBAR_POSITION_LEFT : RecyclerListView.SCROLLBAR_POSITION_RIGHT);
        botsSearchListView.setLayoutManager(botsSearchLayoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        botsSearchListView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);

        loadingView = new FlickerLoadingView(context);
        loadingView.setViewType(1);
        botsEmptyView = new StickerEmptyView(context, loadingView, StickerEmptyView.STICKER_TYPE_SEARCH);
        botsEmptyView.title.setText(getString(R.string.NoResult));
        botsEmptyView.subtitle.setVisibility(View.GONE);
        botsEmptyView.setVisibility(View.GONE);
        botsEmptyView.addView(loadingView, 0);
        botsEmptyView.showProgress(true, false);
        botsSearchContainer.addView(botsEmptyView);
        botsSearchContainer.addView(botsSearchListView);
        botsSearchListView.setEmptyView(botsEmptyView);
        botsSearchListView.setAdapter(botsSearchAdapter = new DialogsBotsAdapter(botsSearchListView, context, currentAccount, folderId, false, null) {
            @Override
            public void update(boolean animated) {
                super.update(animated);
                botsEmptyView.showProgress(loadingMessages || loadingBots || searchMessages == null || !searchMessages.isEmpty(), animated);
                botsEmptyView.title.setText(getString(R.string.NoResult));
                botsEmptyView.subtitle.setVisibility(View.GONE);
            }

            @Override
            protected void hideKeyboard() {
                AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
            }
        });
        botsSearchListView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
                }
            }
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                botsSearchAdapter.checkBottom();
                onPageScrolled(dx, dy);
            }
        });
        botsSearchListView.addEdgeEffectListener(this::invalidateBlur);

        hashtagSearchContainer = new FrameLayout(context);

        hashtagItemAnimator = new DefaultItemAnimator() {
            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                invalidate();
            }
        };
        hashtagItemAnimator.setSupportsChangeAnimations(false);
        hashtagItemAnimator.setDelayAnimations(false);
        hashtagItemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        hashtagItemAnimator.setDurations(350);

        hashtagSearchListView = new RecyclerListView(context);
        hashtagSearchListView.setRoundedPressFeedback(true);
        hashtagSearchListView.setItemAnimator(hashtagItemAnimator);
        hashtagSearchListView.setPivotY(0);
        hashtagSearchListView.setVerticalScrollBarEnabled(true);
        hashtagSearchListView.setInstantClick(true);
        hashtagSearchListView.setVerticalScrollbarPosition(LocaleController.isRTL ? RecyclerListView.SCROLLBAR_POSITION_LEFT : RecyclerListView.SCROLLBAR_POSITION_RIGHT);
        hashtagSearchListView.setLayoutManager(hashtagSearchLayoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        hashtagSearchListView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
        hashtagSearchListView.setClipToPadding(false);

        loadingView = new FlickerLoadingView(context);
        loadingView.setViewType(1);
        hashtagEmptyView = new StickerEmptyView(context, loadingView, StickerEmptyView.STICKER_TYPE_SEARCH);
        hashtagEmptyView.title.setText(getString(R.string.NoResult));
        hashtagEmptyView.subtitle.setVisibility(View.GONE);
        hashtagEmptyView.setVisibility(View.GONE);
        hashtagEmptyView.addView(loadingView, 0);
        hashtagEmptyView.showProgress(true, false);
        hashtagSearchContainer.addView(hashtagEmptyView);
        hashtagSearchContainer.addView(hashtagSearchListView);
        hashtagSearchListView.setEmptyView(hashtagEmptyView);
        hashtagSearchListView.setAdapter(hashtagSearchAdapter = new HashtagsSearchAdapter(hashtagSearchListView, context, currentAccount, folderId, null) {
            @Override
            public void update(boolean animated) {
                super.update(animated);
                hashtagEmptyView.showProgress(false, animated);
                hashtagEmptyView.title.setText(getString(R.string.NoResult));
                hashtagEmptyView.subtitle.setVisibility(View.GONE);
            }

            @Override
            protected void scrollToTop(boolean ifAtTop) {
                if (ifAtTop && hashtagSearchListView.canScrollVertically(-1)) return;
                hashtagSearchLayoutManager.scrollToPositionWithOffset(0, 0);
            }
        });
        hashtagSearchListView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    AndroidUtilities.hideKeyboard(fragment.getParentActivity().getCurrentFocus());
                }
            }
            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (expandedPublicPosts) {
                    hashtagSearchAdapter.checkBottom();
                }
                onPageScrolled(dx, dy);
            }
        });
        hashtagSearchListView.addEdgeEffectListener(this::invalidateBlur);

        postsAreNew = false;
        postsSearchContainer = new PostsSearchContainer(context, fragment);
        postsSearchContainer.listView.setClipToPadding(false);
        postsSearchContainer.listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);
                onPageScrolled(dx, dy);
            }
        });
        postsSearchContainer.listView.addEdgeEffectListener(this::invalidateBlur);

        setAdapter(viewPagerAdapter = new ViewPagerAdapter());
    }

    protected void onPageScrolled(int dx, int dy) {

    }

    public boolean isDownloadsTab(int position) {
        return viewPagerAdapter != null && position >= 0 && position < viewPagerAdapter.getItemCount()
                && viewPagerAdapter.getItemViewType(position) == 2;
    }

    public ActionBarMenu getActionMode() {
        return actionMode;
    }

    public ActionBarMenuItem getSpeedItem() {
        return speedItem;
    }

    public void onTextChanged(String text) {
        boolean reset = !attached || TextUtils.isEmpty(lastSearchString);
        dialogsSearchDirty = true;
        lastSearchString = text;
        if (getCurrentView() != channelsSearchContainer && !TextUtils.equals(text, channelsSearchAdapter.query)) {
            if (channelsVisible()) channelsSearchAdapter.search(text);
            else channelsSearchAdapter.invalidateQuery();
        }
        if (expandedPublicPosts && hashtagSearchAdapter.getHashtag(text) == null) {
            collapsePublicPosts();
            return;
        }
        search(getCurrentView(), getCurrentPosition(), text, reset);
    }

    protected long getDialogId(String query) {
        return 0;
    }

    public void updateTabs() {
        updateTabs(false);
    }

    private int selectedSearchPosition() {
        return tabsView != null && tabsView.isAnimatingIndicator()
                ? tabsView.getCurrentPosition() : getSelectionForRebind();
    }

    private int selectedSearchType(int position) {
        return position >= 0 && position < viewPagerAdapter.getItemCount()
                ? viewPagerAdapter.getItemViewType(position) : 1;
    }

    public void updateTabs(boolean animated) {
        final int oldPosition = selectedSearchPosition();
        final int type = selectedSearchType(oldPosition);
        final int count = viewPagerAdapter.getItemCount();
        final int downloads = viewPagerAdapter.getPositionForViewType(2);
        viewPagerAdapter.updateItems();
        final int position = viewPagerAdapter.getPositionForViewType(type);
        final boolean changed = count != viewPagerAdapter.getItemCount()
                || downloads != viewPagerAdapter.getPositionForViewType(2);
        if (position != oldPosition || changed && (getViewPages()[1] != null
                || tabsView != null && tabsView.isAnimatingIndicator())) {
            rebindCurrentPage(position);
            return;
        }
        fillTabs(animated);
        if (tabsView != null) {
            tabsView.finishAddingTabs();
        }
    }

    public boolean includeFolder() {
        for (int i = 0; i < currentSearchFilters.size(); i++) {
            FiltersView.MediaFilterData data = currentSearchFilters.get(i);
            if (data.filterType == FiltersView.FILTER_TYPE_ARCHIVE) {
                return true;
            }
        }
        return false;
    }

    private void search(View view, int position, String query, boolean reset) {
        if (TextUtils.isEmpty(query)) {
            emptyView.subtitle.setVisibility(View.GONE);
        } else {
            emptyView.subtitle.setVisibility(View.VISIBLE);
            emptyView.subtitle.setText(LocaleController.formatString(R.string.NoResultFoundFor2, query));
        }
        long forumDialogId = dialogsSearchAdapter.delegate != null ? dialogsSearchAdapter.delegate.getSearchForumDialogId() : 0;
        long dialogId = position == 0 ? 0 : forumDialogId;
        long minDate = 0;
        long maxDate = 0;
        boolean includeFolder = false;
        for (int i = 0; i < currentSearchFilters.size(); i++) {
            FiltersView.MediaFilterData data = currentSearchFilters.get(i);
            if (data.filterType == FiltersView.FILTER_TYPE_CHAT) {
                if (data.chat instanceof TLGen_User) {
                    dialogId = ((TLGen_User) data.chat).id;
                } else if (data.chat instanceof TLGen_Chat) {
                    if (ChatObject.isCommunity((TLGen_Chat) data.chat)) {
                    } else {
                        dialogId = -((TLGen_Chat) data.chat).id;
                    }
                }
            } else if (data.filterType == FiltersView.FILTER_TYPE_DATE) {
                minDate = data.dateData.minDate;
                maxDate = data.dateData.maxDate;
            } else if (data.filterType == FiltersView.FILTER_TYPE_ARCHIVE) {
                includeFolder = true;
            }
        }

        if (view == channelsSearchContainer) {
            boolean refreshResults = !TextUtils.isEmpty(query) && TextUtils.equals(query, channelsSearchAdapter.query)
                    && (pendingHiddenChannels || channelsSearchAdapter.recommendationsChanged());
            pendingHiddenChannels = false;
            if (refreshResults) {
                channelsSearchAdapter.update(false);
            } else {
                channelsSearchAdapter.search(query);
            }
            channelsEmptyView.setKeyboardHeight(keyboardSize, false);
        } else if (view == botsSearchContainer) {
            botsSearchAdapter.search(query);
            botsEmptyView.setKeyboardHeight(keyboardSize, false);
            if (TextUtils.isEmpty(query)) {
                botsSearchAdapter.checkBottom();
            }
        } else if (view == postsSearchContainer) {
            postsSearchContainer.search(query);
        } else if (view == hashtagSearchContainer) {
            if (hashtagSearchAdapter.getHashtag(query) == null) {
                return;
            }
            if (reset) {
                hashtagSearchLayoutManager.scrollToPositionWithOffset(0, 0);
            }
            hashtagSearchAdapter.search(query);
            hashtagEmptyView.setKeyboardHeight(keyboardSize, false);
        } else if (view == searchContainer) {
            final boolean wasFiltered = noMediaFiltersSearchView.getTag() != null;
            dialogsSearchDirty = false;
            if (dialogId == 0 && communityId == 0 && minDate == 0 && maxDate == 0 || forumDialogId != 0) {
                dialogsSearchAdapter.searchDialogs(query, includeFolder ? 1 : 0, true);
                dialogsSearchAdapter.setFiltersDelegate(filteredSearchViewDelegate, false);
                noMediaFiltersSearchView.animate().setListener(null).cancel();
                noMediaFiltersSearchView.setDelegate(null, false);
                if (reset) {
                    emptyView.showProgress(!dialogsSearchAdapter.isSearching(), false);
                    emptyView.showProgress(dialogsSearchAdapter.isSearching(), false);
                } else {
                    if (!dialogsSearchAdapter.hasRecentSearch()) {
                        emptyView.showProgress(dialogsSearchAdapter.isSearching(), true);
                    }
                }
                if (reset) {
                    noMediaFiltersSearchView.setVisibility(View.GONE);
                } else {
                    if (noMediaFiltersSearchView.getVisibility() != View.GONE) {
                        noMediaFiltersSearchView.animate().alpha(0).setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                noMediaFiltersSearchView.setVisibility(View.GONE);
                            }
                        }).setDuration(150).start();
                    }
                }
                noMediaFiltersSearchView.setTag(null);
            } else {
                noMediaFiltersSearchView.setTag(1);
                noMediaFiltersSearchView.setDelegate(filteredSearchViewDelegate, false);
                noMediaFiltersSearchView.animate().setListener(null).cancel();
                if (reset) {
                    noMediaFiltersSearchView.setVisibility(View.VISIBLE);
                    noMediaFiltersSearchView.setAlpha(1f);
                } else {
                    if (noMediaFiltersSearchView.getVisibility() != View.VISIBLE) {
                        noMediaFiltersSearchView.setVisibility(View.VISIBLE);
                        noMediaFiltersSearchView.setAlpha(0f);
                        reset = true;
                    }
                    noMediaFiltersSearchView.animate().alpha(1f).setDuration(150).start();
                }
                noMediaFiltersSearchView.search(dialogId, communityId, minDate, maxDate, null, includeFolder, query, reset);
            }
            if (wasFiltered != (noMediaFiltersSearchView.getTag() != null)) {
                searchListView.checkIfEmpty();
            }
            emptyView.setKeyboardHeight(keyboardSize, false);
            noMediaFiltersSearchView.setKeyboardHeight(keyboardSize, false);
        } else if (view instanceof FilteredSearchView) {
            ((FilteredSearchView) view).setUseFromUserAsAvatar(forumDialogId != 0);
            ((FilteredSearchView) view).setKeyboardHeight(keyboardSize, false);
            ViewPagerAdapter.Item item = viewPagerAdapter.items.get(position);
            ((FilteredSearchView) view).search(dialogId, communityId, minDate, maxDate, FiltersView.filters[item.filterIndex], includeFolder, query, reset);
        } else if (view instanceof SearchDownloadsContainer) {
            ((SearchDownloadsContainer) view).setKeyboardHeight(keyboardSize, false);
            ((SearchDownloadsContainer) view).search(query);
        }
    }

    @Nullable
    public SearchDownloadsContainer getDownloadsContainer() {
        return downloadsContainer;
    }

    public void onResume() {
        if (dialogsSearchAdapter != null) {
            dialogsSearchAdapter.notifyDataSetChanged();
        }
    }

    public void removeSearchFilter(FiltersView.MediaFilterData filterData) {
        if (currentSearchFilters.remove(filterData)) dialogsSearchDirty = true;
    }

    public boolean addSearchFilter(FiltersView.MediaFilterData filter) {
        if (!currentSearchFilters.isEmpty()) {
            for (int i = 0; i < currentSearchFilters.size(); i++) {
                if (filter.isSameType(currentSearchFilters.get(i))) {
                    return false;
                }
            }
        }
        dialogsSearchDirty = true;
        currentSearchFilters.add(filter);
        return true;
    }

    public ArrayList<FiltersView.MediaFilterData> getCurrentSearchFilters() {
        return currentSearchFilters;
    }

    public void clear() {
        if (!currentSearchFilters.isEmpty()) {
            currentSearchFilters.clear();
            dialogsSearchDirty = true;
        }
        collapsePublicPosts();
    }

    public void collapsePublicPosts() {
        if (!expandedPublicPosts) return;
        int selectedType = selectedSearchType(selectedSearchPosition());
        expandedPublicPosts = false;
        hashtagSearchAdapter.cancel();
        viewPagerAdapter.updateItems();
        int position = viewPagerAdapter.getPositionForViewType(selectedType);
        rebindCurrentPage(position);
        if (position != 0) {
            dialogsSearchAdapter.searchDialogs(lastSearchString, includeFolder() ? 1 : 0, true);
        }
    }

    public void setFilteredSearchViewDelegate(FilteredSearchView.Delegate filteredSearchViewDelegate) {
        this.filteredSearchViewDelegate = filteredSearchViewDelegate;
    }

    private void showActionMode(boolean show) {
        if (isActionModeShowed == show) {
            return;
        }
        if (show && parent.getActionBar().isActionModeShowed()) {
            return;
        }
        if (show && !parent.getActionBar().actionModeIsExist(actionModeTag)) {
            actionMode = parent.getActionBar().createActionMode(true, actionModeTag);

            if (parent.hasMainTabs) {
                actionModeCloseView = new ImageView(getContext());
                actionModeCloseView.setScaleType(ImageView.ScaleType.CENTER);
                actionModeCloseView.setImageDrawable(new BackDrawable(true));
                ThemeBind.colorFilter(actionModeCloseView, Theme.key_actionBarActionModeDefaultIcon, PorterDuff.Mode.MULTIPLY);
                ThemeBind.selectorBackground(actionModeCloseView, Theme.createSelectorDrawable(Theme.getColor(Theme.key_actionBarActionModeDefaultSelector)), null, ThemeBind.of(Theme.key_actionBarActionModeDefaultSelector));
                actionModeCloseView.setOnClickListener(v -> hideActionMode());
                actionMode.addView(actionModeCloseView, LayoutHelper.createLinear(54, 54, 0f, Gravity.CENTER_VERTICAL));
            }

            selectedMessagesCountTextView = new ThemedNumberTextView(actionMode.getContext());
            selectedMessagesCountTextView.setTextSize(18);
            selectedMessagesCountTextView.setTypeface(AndroidUtilities.bold());
            ThemeBind.custom((ThemedNumberTextView) selectedMessagesCountTextView, 101, Theme.key_actionBarActionModeDefaultIcon, null, ThemedNumberTextView::getAppliedColor, ThemedNumberTextView::setAppliedColor);
            actionMode.addView(selectedMessagesCountTextView, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1.0f, parent.hasMainTabs ? 18 : 72, 0, 0, 0));
            selectedMessagesCountTextView.setOnTouchListener((v, event) -> true);

            speedItem = actionMode.addItemWithWidth(speedItemId, R.drawable.avd_speed, AndroidUtilities.dp(54), getString(R.string.AccDescrPremiumSpeed));
            if (speedItem.getIconView() != null) {
                ThemeBind.colorFilter(speedItem.getIconView(), Theme.key_actionBarActionModeDefaultIcon, PorterDuff.Mode.SRC_IN);
            }
            gotoItem = actionMode.addItemWithWidth(gotoItemId, R.drawable.msg_message, AndroidUtilities.dp(54), getString(R.string.AccDescrGoToMessage));
            forwardItem = actionMode.addItemWithWidth(forwardItemId, R.drawable.msg_forward, AndroidUtilities.dp(54), getString(R.string.Forward));
            deleteItem = actionMode.addItemWithWidth(deleteItemId, R.drawable.msg_delete, AndroidUtilities.dp(54), getString(R.string.Delete));
        }
        if (selectedMessagesCountTextView != null) {
            boolean isForumSearch = dialogsSearchAdapter != null && dialogsSearchAdapter.delegate != null && dialogsSearchAdapter.delegate.getSearchForumDialogId() != 0;
            ((MarginLayoutParams) selectedMessagesCountTextView.getLayoutParams()).leftMargin = AndroidUtilities.dp((parent.hasMainTabs ? 18 : 72) + (isForumSearch ? 56 : 0));
            selectedMessagesCountTextView.setLayoutParams(selectedMessagesCountTextView.getLayoutParams());
        }
        if (parent.getActionBar().getBackButton() != null && parent.getActionBar().getBackButton().getDrawable() instanceof MenuDrawable) {
            BackDrawable backDrawable = new BackDrawable(false);
            parent.getActionBar().setBackButtonDrawable(backDrawable);
            backDrawable.setColorFilter(null);
        }
        isActionModeShowed = show;
        if (show) {
            AndroidUtilities.hideKeyboard(parent.getParentActivity().getCurrentFocus());
            parent.getActionBar().showActionMode();
            selectedMessagesCountTextView.setNumber(selectedFiles.size(), false);
            speedItem.setVisibility(isSpeedItemVisible() ? View.VISIBLE : View.GONE);
            gotoItem.setVisibility(View.VISIBLE);
            forwardItem.setVisibility(View.VISIBLE);
            deleteItem.setVisibility(View.VISIBLE);
        } else {
            parent.getActionBar().hideActionMode();
            selectedFiles.clear();
            for (int i = 0; i < getChildCount(); i++) {
                if (getChildAt(i) instanceof FilteredSearchView) {
                    ((FilteredSearchView)getChildAt(i)).update();
                }
                if (getChildAt(i) instanceof SearchDownloadsContainer) {
                    ((SearchDownloadsContainer) getChildAt(i)).update(true);
                }
            }
            if (noMediaFiltersSearchView != null) {
                noMediaFiltersSearchView.update();
            }
            int n = viewsByType.size();
            for (int i = 0; i < n; i++) {
                View v = viewsByType.valueAt(i);
                if (v instanceof FilteredSearchView) {
                    ((FilteredSearchView) v).update();
                }
            }
        }
    }

    private boolean isSpeedItemVisible() {
        if (UserConfig.getInstance(currentAccount).isPremium() || MessagesController.getInstance(currentAccount).premiumFeaturesBlocked()) {
            return false;
        }
        for (MessageObject obj : selectedFiles.values()) {
            if (obj.getDocument() != null && obj.getDocument().size >= 150 * 1024 * 1024) {
                return true;
            }
        }
        return false;
    }

    public void onActionBarItemClick(int id) {
        if (id == deleteItemId) {
            if (parent == null || parent.getParentActivity() == null) {
                return;
            }
            ArrayList<MessageObject> messageObjects = new ArrayList<>(selectedFiles.values());
            AlertDialog.Builder builder = new AlertDialog.Builder(parent.getParentActivity());
            builder.setTitle(LocaleController.formatPluralString("RemoveDocumentsTitle", selectedFiles.size()));

            SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder();
            spannableStringBuilder
                    .append(AndroidUtilities.replaceTags(LocaleController.formatPluralString("RemoveDocumentsMessage", selectedFiles.size())))
                    .append("\n\n")
                    .append(getString(R.string.RemoveDocumentsAlertMessage));

            builder.setMessage(spannableStringBuilder);
            builder.setNegativeButton(getString(R.string.Cancel), (dialogInterface, i) -> dialogInterface.dismiss());
            builder.setPositiveButton(getString(R.string.Delete), (dialogInterface, i) -> {
                dialogInterface.dismiss();
                parent.getDownloadController().deleteRecentFiles(messageObjects);
                hideActionMode();
            });
            AlertDialog alertDialog = builder.show();
            TextView button = (TextView) alertDialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (button != null) {
                ThemeBind.textColor(button, Theme.key_text_RedBold);
            }

        } else if (id == speedItemId) {
            if (!isSpeedItemVisible()) {
                return;
            }

            parent.showDialog(new PremiumFeatureBottomSheet(parent, PremiumPreviewFragment.PREMIUM_FEATURE_DOWNLOAD_SPEED, true));
        } else if (id == gotoItemId) {
            if (selectedFiles.size() != 1) {
                return;
            }
            MessageObject messageObject = selectedFiles.values().iterator().next();
            goToMessage(messageObject);
        } else if (id == forwardItemId) {
            Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
            DialogsActivity fragment = new DialogsActivity(args);
            fragment.setDelegate((fragment1, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                ArrayList<MessageObject> fmessages = new ArrayList<>();
                Iterator<FilteredSearchView.MessageHashId> idIterator = selectedFiles.keySet().iterator();
                while (idIterator.hasNext()) {
                    FilteredSearchView.MessageHashId hashId = idIterator.next();
                    fmessages.add(selectedFiles.get(hashId));
                }
                selectedFiles.clear();

                showActionMode(false);

                if (dids.size() > 1 || dids.get(0).dialogId == AccountInstance.getInstance(currentAccount).getUserConfig().getClientUserId() || message != null) {
                    for (int a = 0; a < dids.size(); a++) {
                        long did = dids.get(a).dialogId;
                        if (message != null) {
                            AccountInstance.getInstance(currentAccount).getSendMessagesHelper().sendMessage(SendMessagesHelper.SendMessageParams.of(message.toString(), did, null, null, null, true, null, null, null, true, 0, 0, null, false));
                        }
                        AccountInstance.getInstance(currentAccount).getSendMessagesHelper().sendMessage(fmessages, did, false, false, true, 0, null, -1, 0);
                    }
                    fragment1.finishFragment();
                } else {
                    long did = dids.get(0).dialogId;
                    Bundle args1 = new Bundle();
                    args1.putBoolean("scrollToTopOnResume", true);
                    if (DialogObject.isEncryptedDialog(did)) {
                        args1.putInt("enc_id", DialogObject.getEncryptedChatId(did));
                    } else {
                        if (DialogObject.isUserDialog(did)) {
                            args1.putLong("user_id", did);
                        } else {
                            args1.putLong("chat_id", -did);
                        }
                        if (!AccountInstance.getInstance(currentAccount).getMessagesController().checkCanOpenChat(args1, fragment1)) {
                            return true;
                        }
                    }
                    ChatActivity chatActivity = new ChatActivity(args1);
                    fragment1.presentFragment(chatActivity, true);
                    chatActivity.showFieldPanelForForward(true, fmessages);
                }
                return true;
            });
            parent.presentFragment(fragment);
        }
    }

    @Override
    public void goToMessage(MessageObject messageObject) {
        parent.presentFragment(createFragmentFromMessage(currentAccount, messageObject));
        showActionMode(false);
    }

    public static BaseFragment createFragmentFromMessage(final int currentAccount, MessageObject messageObject) {
        Bundle args = new Bundle();
        long dialogId = messageObject.getDialogId();
        if (DialogObject.isEncryptedDialog(dialogId)) {
            args.putInt("enc_id", DialogObject.getEncryptedChatId(dialogId));
        } else if (DialogObject.isUserDialog(dialogId)) {
            args.putLong("user_id", dialogId);
        } else {
            TLGen_Chat chat = AccountInstance.getInstance(currentAccount).getMessagesController().getChat(-dialogId);
            if (chat != null && chat.migrated_to != null) {
                args.putLong("migrated_to", dialogId);
                dialogId = -chat.migrated_to.channel_id;
            }
            args.putLong("chat_id", -dialogId);
        }
        args.putInt("message_id", messageObject.getId());
        return new ChatActivity(args);
    }

    @Override
    public int getFolderId() {
        return folderId;
    }

    @Override
    public boolean actionModeShowing() {
        return isActionModeShowed;
    }

    public void hideActionMode() {
        showActionMode(false);
    }

    public void toggleItemSelection(MessageObject message, View view, int a) {
        FilteredSearchView.MessageHashId hashId = new FilteredSearchView.MessageHashId(message.getId(), message.getDialogId());
        if (selectedFiles.containsKey(hashId)) {
            selectedFiles.remove(hashId);
        } else {
            if (selectedFiles.size() >= 100) {
                return;
            }
            selectedFiles.put(hashId, message);
        }
        if (selectedFiles.size() == 0) {
            showActionMode(false);
        } else {
            selectedMessagesCountTextView.setNumber(selectedFiles.size(), true);
            if (gotoItem != null) {
                gotoItem.setVisibility(selectedFiles.size() == 1 ? View.VISIBLE : View.GONE);
            }
            if (speedItem != null) {
                boolean visible = isSpeedItemVisible();
                int v = visible ? View.VISIBLE : View.GONE;
                if (speedItem.getVisibility() != v) {
                    speedItem.setVisibility(v);

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        AnimatedVectorDrawable drawable = (AnimatedVectorDrawable) speedItem.getIconView().getDrawable();
                        ThemeBind.drawableColorFilter(this, drawable, Theme.key_actionBarActionModeDefaultIcon, PorterDuff.Mode.SRC_IN);
                        if (visible) {
                            drawable.start();
                        } else {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                drawable.reset();
                            } else {
                                drawable.setVisible(false, true);
                            }
                        }
                    }
                }
            }
            if (deleteItem != null) {
                boolean canShowDelete = true;
                Set<FilteredSearchView.MessageHashId> keySet = selectedFiles.keySet();
                for (FilteredSearchView.MessageHashId key : keySet) {
                    if (!selectedFiles.get(key).isDownloadingFile) {
                        canShowDelete = false;
                        break;
                    }
                }
                deleteItem.setVisibility(canShowDelete ? View.VISIBLE : View.GONE);
            }
        }
        if (view instanceof SharedDocumentCell) {
            ((SharedDocumentCell) view).setChecked(selectedFiles.containsKey(hashId), true);
        } else if (view instanceof SharedPhotoVideoCell) {
            ((SharedPhotoVideoCell) view).setChecked(a, selectedFiles.containsKey(hashId), true);
        } else if (view instanceof SharedLinkCell) {
            ((SharedLinkCell) view).setChecked(selectedFiles.containsKey(hashId), true);
        } else if (view instanceof SharedAudioCell) {
            ((SharedAudioCell) view).setChecked(selectedFiles.containsKey(hashId), true);
        } else if (view instanceof ContextLinkCell) {
            ((ContextLinkCell) view).setChecked(selectedFiles.containsKey(hashId), true);
        } else if (view instanceof DialogCell) {
            ((DialogCell) view).setChecked(selectedFiles.containsKey(hashId), true);
        }
    }

    @Override
    public boolean isSelected(FilteredSearchView.MessageHashId messageHashId) {
        return selectedFiles.containsKey(messageHashId);
    }

    @Override
    public void showActionMode() {
        showActionMode(true);
    }

    @Override
    protected void onItemSelected(View currentPage, View oldPage, int position, int oldPosition) {
        syncDialogsSearch(currentPage);
        if (position == 0) {
            if (noMediaFiltersSearchView.getTag() != null) {
                noMediaFiltersSearchView.setDelegate(filteredSearchViewDelegate, false);
                dialogsSearchAdapter.setFiltersDelegate(null, false);
            } else {
                noMediaFiltersSearchView.setDelegate(null, false);
                dialogsSearchAdapter.setFiltersDelegate(filteredSearchViewDelegate, true);
            }
        } else if (currentPage instanceof FilteredSearchView) {
            boolean update = false;
            if (oldPosition == 0 && noMediaFiltersSearchView.getTag() == null) {
                update = true;
            }
            ((FilteredSearchView) currentPage).setDelegate(filteredSearchViewDelegate, update);
        }
        if (oldPage == currentPage) {
            return;
        } else if (oldPage instanceof FilteredSearchView) {
            ((FilteredSearchView) oldPage).setDelegate(null, false);
        } else if (oldPage == searchContainer) {
            dialogsSearchAdapter.setFiltersDelegate(null, false);
            noMediaFiltersSearchView.setDelegate(null, false);
        }
    }

    public void getThemeDescriptions(ArrayList<ThemeDescription> arrayList) {
        for (int i = 0; i < searchListView.getChildCount(); ++i) {
            View child = searchListView.getChildAt(i);
            if (child instanceof ProfileSearchCell || child instanceof DialogCell || child instanceof HashtagSearchCell) {
                arrayList.add(new ThemeDescription(child, ThemeDescription.FLAG_BACKGROUND, null, null, null, null, Theme.key_windowBackgroundWhite));
            }
        }

        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i) instanceof FilteredSearchView) {
                arrayList.addAll(((FilteredSearchView) getChildAt(i)).getThemeDescriptions());
            }
        }

        int n = viewsByType.size();
        for (int i = 0; i < n; i++) {
            View v = viewsByType.valueAt(i);
            if (v instanceof FilteredSearchView) {
                arrayList.addAll(((FilteredSearchView) v).getThemeDescriptions());
            }
        }
        if (noMediaFiltersSearchView != null) {
            arrayList.addAll(noMediaFiltersSearchView.getThemeDescriptions());
        }

        arrayList.add(new ThemeDescription(emptyView.title, ThemeDescription.FLAG_TEXTCOLOR, null, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        arrayList.add(new ThemeDescription(emptyView.subtitle, ThemeDescription.FLAG_TEXTCOLOR, null, null, null, null, Theme.key_windowBackgroundWhiteGrayText));
        arrayList.addAll(SimpleThemeDescription.createThemeDescriptions(()-> {
            if (selectedMessagesCountTextView != null) {
                selectedMessagesCountTextView.setTextColor(Theme.getColor(Theme.key_actionBarActionModeDefaultIcon));
            }
        }, Theme.key_actionBarActionModeDefaultIcon));
    }

    private static class ThemedNumberTextView extends NumberTextView {
        private int appliedColor;

        public ThemedNumberTextView(Context context) {
            super(context);
        }

        @Override
        public void setTextColor(int value) {
            super.setTextColor(value);
            appliedColor = value;
        }

        private static int getAppliedColor(ThemedNumberTextView view) {
            return view.appliedColor;
        }

        private static void setAppliedColor(ThemedNumberTextView view, int color) {
            view.setTextColor(color);
        }
    }

    public void updateColors() {
        if (postsSearchContainer != null) {
            postsSearchContainer.updateColors();
        }
    }

    private void syncDialogsSearch(View page) {
        if (dialogsSearchDirty && page == searchContainer) {
            search(page, 0, lastSearchString, true);
        }
    }

    public void reset() {
        setPosition(0);
        syncDialogsSearch(getCurrentView());
        if (dialogsSearchAdapter.getItemCount() > 0) {
            searchLayoutManager.scrollToPositionWithOffset(0, 0);
        }
        if (channelsSearchLayoutManager != null) {
            channelsSearchLayoutManager.scrollToPositionWithOffset(0, 0);
        }
        if (botsSearchLayoutManager != null) {
            botsSearchLayoutManager.scrollToPositionWithOffset(0, 0);
        }
        if (hashtagSearchLayoutManager != null) {
            hashtagSearchLayoutManager.scrollToPositionWithOffset(0, 0);
        }
        viewsByType.clear();
    }

    public void setPosition(int position) {
        if (position < 0 || viewPagerAdapter != null && position >= viewPagerAdapter.getItemCount()) {
            return;
        }
        super.setPosition(position);
        viewsByType.clear();
        if (tabsView != null) {
            tabsView.selectTabWithId(position, 1f);
        }
        invalidate();
    }

    private int pagesPaddingTop, pagesPaddingBottom;
    private int pagesPanelInset;
    private final WeakHashMap<RecyclerView, PanelScrollAnchor> panelScrollAnchors = new WeakHashMap<>();

    private static final class PanelScrollAnchor {
        RecyclerView.Adapter adapter;
        int position, top, offset, padding;
    }

    public void setPagesPaddingWithPanel(int top, int bottom, int panelInset, boolean doNotRequestLayout) {
        final int delta = panelInset - pagesPanelInset;
        final ArrayList<Runnable> anchors = new ArrayList<>();
        if (pagesPaddingTop != 0 && (delta != 0 || !panelScrollAnchors.isEmpty())) {
            Set<RecyclerView> visited = new HashSet<>();
            capturePanelAnchors(this, top, anchors, visited);
            capturePanelAnchors(searchListView, top, anchors, visited);
            capturePanelAnchors(noMediaFiltersSearchView, top, anchors, visited);
            capturePanelAnchors(channelsSearchContainer, top, anchors, visited);
            capturePanelAnchors(botsSearchContainer, top, anchors, visited);
            capturePanelAnchors(hashtagSearchContainer, top, anchors, visited);
            capturePanelAnchors(postsSearchContainer, top, anchors, visited);
            capturePanelAnchors(downloadsContainer, top, anchors, visited);
            for (int i = 0; i < viewsByType.size(); i++) {
                capturePanelAnchors(viewsByType.valueAt(i), top, anchors, visited);
            }
        }
        pagesPanelInset = panelInset;
        setPagesPadding(top, bottom, doNotRequestLayout);
        for (Runnable anchor : anchors) anchor.run();
    }

    private void capturePanelAnchors(View view, int padding, ArrayList<Runnable> anchors, Set<RecyclerView> visited) {
        if (view instanceof RecyclerView) {
            RecyclerView list = (RecyclerView) view;
            if (!visited.add(list)) return;
            if (!(list.getLayoutManager() instanceof LinearLayoutManager) || list.isComputingLayout()) return;
            final boolean updating = list.hasPendingAdapterUpdates();
            if (updating && (list != searchListView || list.getAdapter() != dialogsSearchAdapter
                    || list.getScrollState() != RecyclerView.SCROLL_STATE_IDLE
                    || dialogsSearchAdapter.getItemCount() == 0)) return;
            LinearLayoutManager layout = (LinearLayoutManager) list.getLayoutManager();
            if (layout.getOrientation() != RecyclerView.VERTICAL || layout.getReverseLayout()
                    || layout.getStackFromEnd() || layout.isSmoothScrolling()) return;
            PanelScrollAnchor pending = panelScrollAnchors.remove(list);
            boolean owned = pending != null && pending.adapter == list.getAdapter()
                    && layout.hasPendingScrollPosition(pending.position, pending.offset);
            if (layout.hasPendingScrollPosition() && !owned) return;
            int position = owned ? pending.position : layout.findFirstVisibleItemPosition();
            View first = owned ? null : layout.findViewByPosition(position);
            if (position == RecyclerView.NO_POSITION || !owned && first == null) return;
            int oldPadding = owned ? pending.padding : list.getPaddingTop();
            int delta = padding - oldPadding;
            if (delta == 0) {
                if (owned) panelScrollAnchors.put(list, pending);
                return;
            }
            int oldTop = owned ? pending.top : layout.getDecoratedTop(first);
            if (updating && (position != 0 || oldTop < oldPadding - 1)) return;
            int target = position == 0
                    ? delta > 0 && oldTop >= oldPadding - 1 ? oldTop + delta
                    : delta < 0 ? Math.min(oldTop, oldPadding + delta) : oldTop
                    : oldTop;
            anchors.add(() -> {
                PanelScrollAnchor anchor = new PanelScrollAnchor();
                anchor.adapter = list.getAdapter();
                anchor.position = position;
                anchor.top = target;
                anchor.padding = list.getPaddingTop();
                anchor.offset = target - anchor.padding;
                panelScrollAnchors.put(list, anchor);
                layout.scrollToPositionWithOffset(position, anchor.offset);
            });
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                capturePanelAnchors(child, padding, anchors, visited);
            }
        }
    }

    public void setPagesPadding(int top, int bottom, boolean doNotRequestLayout) {
        this.pagesPaddingTop = top;
        this.pagesPaddingBottom = bottom;


        searchListView.setPadding(0, pagesPaddingTop, 0, pagesPaddingBottom, doNotRequestLayout);
        noMediaFiltersSearchView.setPagesPaddings(pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        {
            MarginLayoutParams mlp = (MarginLayoutParams) emptyView.getLayoutParams();
            if (mlp.topMargin != pagesPaddingTop || mlp.bottomMargin != pagesPaddingBottom) {
                mlp.topMargin = pagesPaddingTop;
                mlp.bottomMargin = pagesPaddingBottom;
                emptyView.requestLayout();
            }
        }

        setPagesPaddings(channelsSearchContainer, channelsSearchListView, pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        setPagesPaddings(botsSearchContainer, botsSearchListView, pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        setPagesPaddings(hashtagSearchContainer, hashtagSearchListView, pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        postsSearchContainer.setPagesPaddings(pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        if (downloadsContainer != null) {
            downloadsContainer.setPagesPaddings(pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
        }
        for (int i = 0, N = viewsByType.size(); i < N; i++) {
            View v = viewsByType.valueAt(i);
            if (v instanceof FilteredSearchView) {
                ((FilteredSearchView) v).setPagesPaddings(pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
            }
        }
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i) instanceof FilteredSearchView) {
                ((FilteredSearchView) getChildAt(i)).setPagesPaddings(pagesPaddingTop, pagesPaddingBottom, doNotRequestLayout);
            }
        }
    }

    private static void setPagesPaddings(ViewGroup parent, RecyclerListView recyclerListView, int top, int bottom, boolean doNotRequestLayout) {
        parent.setClipToPadding(false);
        parent.setPadding(0, top, 0, bottom);
        recyclerListView.setPadding(0, top, 0, bottom, doNotRequestLayout);
        MarginLayoutParams lp = null;
        lp = (MarginLayoutParams) recyclerListView.getLayoutParams();
        lp.topMargin = -top;
        lp.bottomMargin = -bottom;
    }

    public void setKeyboardHeight(int keyboardSize) {
        this.keyboardSize = keyboardSize;
        boolean animated = getVisibility() == View.VISIBLE && getAlpha() > 0;
        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i) instanceof FilteredSearchView) {
                ((FilteredSearchView) getChildAt(i)).setKeyboardHeight(keyboardSize, animated);
            } else if (getChildAt(i) == searchContainer) {
                emptyView.setKeyboardHeight(keyboardSize, animated);
                noMediaFiltersSearchView.setKeyboardHeight(keyboardSize, animated);
            } else if (getChildAt(i) instanceof SearchDownloadsContainer) {
                ((SearchDownloadsContainer) getChildAt(i)).setKeyboardHeight(keyboardSize, animated);
            } else if (getChildAt(i) == channelsSearchContainer) {
                channelsEmptyView.setKeyboardHeight(keyboardSize, animated);
            }
        }
    }

    public void showOnlyDialogsAdapter(boolean showOnlyDialogsAdapter) {
        this.showOnlyDialogsAdapter = showOnlyDialogsAdapter;
    }

    public void messagesDeleted(long channelId, ArrayList<Integer> markAsDeletedMessages) {
        int n = viewsByType.size();
        for (int i = 0; i < n; i++) {
            View v = viewsByType.valueAt(i);
            if (v instanceof FilteredSearchView) {
               ((FilteredSearchView) v).messagesDeleted(channelId, markAsDeletedMessages);
            }
        }

        for (int i = 0; i < getChildCount(); i++) {
            if (getChildAt(i) instanceof FilteredSearchView) {
                ((FilteredSearchView) getChildAt(i)).messagesDeleted(channelId, markAsDeletedMessages);
            }
        }
        noMediaFiltersSearchView.messagesDeleted(channelId, markAsDeletedMessages);
        if (!selectedFiles.isEmpty()) {
            ArrayList<FilteredSearchView.MessageHashId> toRemove = null;
            ArrayList<FilteredSearchView.MessageHashId> arrayList = new ArrayList<>(selectedFiles.keySet());
            for (int k = 0; k < arrayList.size(); k++) {
                FilteredSearchView.MessageHashId hashId = arrayList.get(k);
                MessageObject messageObject = selectedFiles.get(hashId);
                if (messageObject != null) {
                    long dialogId = messageObject.getDialogId();
                    int currentChannelId = dialogId < 0 && ChatObject.isChannel((int) -dialogId, currentAccount) ? (int) -dialogId : 0;
                    if (currentChannelId == channelId) {
                        for (int i = 0; i < markAsDeletedMessages.size(); i++) {
                            if (messageObject.getId() == markAsDeletedMessages.get(i)) {
                                toRemove = new ArrayList<>();
                                toRemove.add(hashId);
                            }
                        }
                    }
                }
            }
            if (toRemove != null) {
                for (int a = 0, N = toRemove.size(); a < N; a++) {
                    selectedFiles.remove(toRemove.get(a));
                }
                selectedMessagesCountTextView.setNumber(selectedFiles.size(), true);
                if (gotoItem != null) {
                    gotoItem.setVisibility(selectedFiles.size() == 1 ? View.VISIBLE : View.GONE);
                }
            }
        }
    }

    private static class SearchRow {
        final String key;

        SearchRow(String key) {
            this.key = key;
        }
    }

    private static boolean sameSearchRows(ArrayList<SearchRow> previousRows, ArrayList<SearchRow> nextRows) {
        if (previousRows.size() != nextRows.size()) {
            return false;
        }
        for (int i = 0; i < previousRows.size(); i++) {
            if (!previousRows.get(i).key.equals(nextRows.get(i).key)) {
                return false;
            }
        }
        return true;
    }

    private static ArrayList<SearchRow> snapshotSearchRows(DialogsSearchAdapter adapter) {
        int count = adapter.getItemCount();
        if (count > MAX_SEARCH_SNAPSHOT_ROWS) {
            return null;
        }
        ArrayList<SearchRow> rows = new ArrayList<>(count);
        HashMap<String, Integer> occurrences = new HashMap<>();
        final String presentation = adapter.isSearchWas() ? "results:" : "recent:";
        for (int i = 0; i < count; i++) {
            int type = adapter.getItemViewType(i);
            Object item = adapter.getItem(i);
            String identity;
            if (type == DialogsSearchAdapter.VIEW_TYPE_GRAY_SECTION) {
                identity = "section:" + i;
            } else if (item instanceof TLGen_User) {
                identity = "user:" + ((TLGen_User) item).id;
            } else if (item instanceof TLGen_Chat) {
                identity = "chat:" + ((TLGen_Chat) item).id;
            } else if (item instanceof TLRPC.EncryptedChat) {
                identity = "secret:" + ((TLRPC.EncryptedChat) item).id;
            } else if (item instanceof TLRPC.TL_forumTopic) {
                identity = "topic:" + ((TLRPC.TL_forumTopic) item).id;
            } else if (item instanceof MessageObject) {
                MessageObject message = (MessageObject) item;
                identity = "message:" + message.getDialogId() + ":" + message.getId();
            } else if (item instanceof TLGen_SponsoredPeer) {
                TLGen_SponsoredPeer peer = (TLGen_SponsoredPeer) item;
                identity = "sponsored:" + MessageObject.getPeerId(peer.peer);
            } else if (item instanceof ContactsController.Contact) {
                identity = "contact:" + ((ContactsController.Contact) item).contact_id;
            } else if (item instanceof String) {
                identity = "text:" + item;
            } else if (item != null) {
                identity = "object:" + System.identityHashCode(item);
            } else {
                identity = "placeholder:" + i;
            }
            String baseKey = presentation + type + ":" + identity;
            int occurrence = occurrences.containsKey(baseKey) ? occurrences.get(baseKey) : 0;
            occurrences.put(baseKey, occurrence + 1);
            rows.add(new SearchRow(baseKey + ":" + occurrence));
        }
        for (int i = 0; i < count; i++) {
            if (adapter.getItemViewType(i) != DialogsSearchAdapter.VIEW_TYPE_GRAY_SECTION) continue;
            int firstResult = i + 1;
            while (firstResult < count && adapter.getItemViewType(firstResult) == DialogsSearchAdapter.VIEW_TYPE_GRAY_SECTION) {
                firstResult++;
            }
            if (firstResult < count) {
                rows.set(i, new SearchRow("section-for:" + rows.get(firstResult).key + ":gap:" + (firstResult - i)));
            }
        }
        return rows;
    }

    public void runResultsEnterAnimation() {
    }

    private static final class SearchLayoutManager extends LinearLayoutManager {
        SearchLayoutManager(Context context) {
            super(context, VERTICAL, false);
        }

        @Override
        public boolean supportsPredictiveItemAnimations() {
            return false;
        }
    }

    private static boolean canDispatchSearchDiff(RecyclerView list, DialogsSearchAdapter adapter) {
        return list.getAdapter() == adapter && list.getScrollState() == RecyclerView.SCROLL_STATE_IDLE
                && !list.isComputingLayout() && !list.hasPendingAdapterUpdates();
    }

    private boolean shouldLoadSearchPage() {
        if (searchListView.getAdapter() != dialogsSearchAdapter || dialogsSearchAdapter.isMessagesSearchEndReached()) return false;
        final int first = searchLayoutManager.findFirstVisibleItemPosition();
        final int last = searchLayoutManager.findLastVisibleItemPosition();
        final int count = dialogsSearchAdapter.getItemCount();
        if (first < 0 || last < first || last >= count) return false;
        final int loading = dialogsSearchAdapter.localMessagesLoadingRow;
        return last == count - 1 || (loading >= first && loading <= last && dialogsSearchAdapter.delegate != null
                && dialogsSearchAdapter.delegate.getSearchForumDialogId() != 0);
    }

    private boolean isCurrentSearchPageRequest() {
        return pendingSearchPage == dialogsSearchAdapter.getSearchGeneration()
                && pendingSearchFilter == dialogsSearchAdapter.getFilterRevision();
    }

    private void cancelSearchPage() {
        searchListView.removeCallbacks(requestSearchPage);
        if (pendingPageLayout != null) {
            pendingPageLayout.removeListener();
            pendingPageLayout = null;
        }
        pendingSearchPage = -1;
    }

    private void loadVisibleSearchPage() {
        if (!attached || !searchListView.isAttachedToWindow() || getCurrentView() != searchContainer
                || !searchListView.isShown() || !isCurrentSearchPageRequest()
                || noMediaFiltersSearchView != null && noMediaFiltersSearchView.getTag() != null) {
            cancelSearchPage();
            return;
        }
        if (searchListView.isComputingLayout() || searchListView.hasPendingAdapterUpdates()) {
            if (pendingPageLayout == null) {
                pendingPageLayout = OneShotPreDrawListener.add(searchListView, () -> {
                    pendingPageLayout = null;
                    loadVisibleSearchPage();
                });
            }
            return;
        }
        pendingSearchPage = -1;
        if (shouldLoadSearchPage()) dialogsSearchAdapter.loadMoreSearchMessages();
    }

    private boolean canAnimateSearchRows() {
        if (!isAttachedToWindow() || !isShown() || getAlpha() < 1f) return false;
        return searchListView != null && searchListView.isAttachedToWindow();
    }

    private boolean shouldAnchorSearchStart(int generation, boolean headChanged) {
        if (searchListView == null || searchLayoutManager == null) return false;
        if (searchListView.getScrollState() == RecyclerView.SCROLL_STATE_DRAGGING) {
            positionedSearchGeneration = generation;
            return false;
        }
        if (generation != positionedSearchGeneration) return true;
        if (!headChanged || searchListView.getScrollState() != RecyclerView.SCROLL_STATE_IDLE ||
                searchLayoutManager.hasPendingScrollPosition()) return false;
        View first = searchLayoutManager.findViewByPosition(0);
        return first != null && searchLayoutManager.getDecoratedTop(first) >= searchListView.getPaddingTop()
                && searchLayoutManager.findFirstVisibleItemPosition() == 0;
    }

    private void anchorSearchStart(int generation) {
        if (searchListView.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING) searchListView.stopScroll();
        panelScrollAnchors.remove(searchListView);
        searchLayoutManager.scrollToPositionWithOffset(0, 0);
        positionedSearchGeneration = generation;
    }

    private void scheduleSearchResultsEntrance() {
        if (!canAnimateSearchRows()
                || !searchListView.isShown() || !SharedConfig.animationsEnabled()) {
            return;
        }
        searchResultsEnterListener = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                if (searchResultsEnterListener != this) return true;
                searchListView.getViewTreeObserver().removeOnPreDrawListener(this);
                searchResultsEnterListener = null;
                if (!canAnimateSearchRows() || !searchListView.isShown()
                        || !SharedConfig.animationsEnabled() || searchListView.isComputingLayout()
                        || searchListView.hasPendingAdapterUpdates()
                        || searchListView.getItemAnimator() != itemAnimator || itemAnimator.isRunning()) {
                    return true;
                }
                int count = Math.min(searchListView.getChildCount(), MAX_ANIMATED_SEARCH_ROWS);
                for (int i = 0; i < count; i++) {
                    View child = searchListView.getChildAt(i);
                    if (child.getBottom() <= 0 || child.getTop() >= searchListView.getHeight()
                            || child.getVisibility() != View.VISIBLE
                            || searchListView.getChildAdapterPosition(child) == RecyclerView.NO_POSITION) {
                        continue;
                    }
                    RecyclerView.ViewHolder holder = searchListView.getChildViewHolder(child);
                    holder.setIsRecyclable(false);
                    itemAnimator.animateAdd(holder);
                    searchResultsEntering = true;
                }
                itemAnimator.runPendingAnimations();
                return true;
            }
        };
        searchListView.getViewTreeObserver().addOnPreDrawListener(searchResultsEnterListener);
    }

    private void cancelSearchResultsEntrance() {
        cancelPendingSearchResultsEntrance();
        if (searchResultsEntering) {
            searchResultsEntering = false;
            itemAnimator.endAnimations();
        }
    }

    private void cancelPendingSearchResultsEntrance() {
        if (searchResultsEnterListener != null) {
            searchListView.getViewTreeObserver().removeOnPreDrawListener(searchResultsEnterListener);
            searchResultsEnterListener = null;
        }
    }


    public TabsView getTabsView() {
        return tabsView;
    }

    private NotificationCenter.ObserversGroup observersGroup;

    private boolean channelsVisible() {
        return getVisibility() == VISIBLE && channelsSearchContainer.getParent() == this
                && (!isAttachedToWindow() || isShown() && getWindowVisibility() == VISIBLE);
    }

    private void refreshChannels(boolean animated) {
        pendingHiddenChannels = !channelsVisible();
        if (pendingHiddenChannels) return;
        if (!TextUtils.equals(lastSearchString, channelsSearchAdapter.query)) {
            channelsSearchAdapter.search(lastSearchString);
        } else {
            channelsSearchAdapter.refreshChannels(animated);
        }
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && pendingHiddenChannels && attached) refreshChannels(false);
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (changedView != this && visibility == VISIBLE && pendingHiddenChannels && attached) {
            refreshChannels(false);
        }
    }

    @Override
    public void setVisibility(int visibility) {
        super.setVisibility(visibility);
        if (visibility == VISIBLE && pendingHiddenChannels) {
            refreshChannels(false);
        }
    }

    private void cancelPostedSearchRefresh() {
        if (searchRefreshPosted && searchListView != null) {
            searchListView.removeCallbacks(searchRefreshRunnable);
        }
        searchRefreshPosted = false;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }

        observersGroup = NotificationCenter.getInstance(currentAccount)
            .createObserversGroup(this)
            .add(NotificationCenter.channelRecommendationsLoaded)
            .add(NotificationCenter.dialogDeleted)
            .add(NotificationCenter.dialogsNeedReload)
            .add(NotificationCenter.reloadWebappsHints)
            .add(NotificationCenter.storiesListUpdated);

        attached = true;

        if (searchRefreshPending) {
            dialogsSearchAdapter.notifyDataSetChanged();
        }

        if (channelsSearchAdapter != null) {
            refreshChannels(false);
        }
        if (botsSearchAdapter != null) {
            botsSearchAdapter.update(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        attached = false;
        if (channelsSearchAdapter != null) pendingHiddenChannels = true;
        cancelSearchPage();
        cancelPostedSearchRefresh();
        cancelSearchResultsEntrance();
        cancelSearchEmptyReveal();
        if (observersGroup != null) {
            observersGroup.removeAllObservers();
            observersGroup = null;
        }
    }

    private void deferSearchEmptyReveal() {
        cancelSearchEmptyReveal();
        final int generation = searchEmptyRevealGeneration;
        searchEmptyRevealReady = false;
        searchEmptyRevealRunnable = () -> {
            if (generation != searchEmptyRevealGeneration) {
                return;
            }
            searchEmptyRevealRunnable = null;
            if (searchListView.hasPendingAdapterUpdates() && searchListView.isShown()) {
                searchEmptyRevealLayout = OneShotPreDrawListener.add(searchListView, () -> {
                    searchEmptyRevealLayout = null;
                    finishSearchEmptyAfterAnimations(generation);
                });
            } else {
                finishSearchEmptyAfterAnimations(generation);
            }
        };
        searchListView.postDelayed(searchEmptyRevealRunnable, SEARCH_EMPTY_REVEAL_DELAY_MS);
    }

    private void finishSearchEmptyAfterAnimations(int generation) {
        if (generation != searchEmptyRevealGeneration) return;
        RecyclerView.ItemAnimator animator = searchListView.getItemAnimator();
        Runnable reveal = () -> {
            if (generation != searchEmptyRevealGeneration || !searchListView.isAttachedToWindow()) return;
            searchEmptyRevealReady = true;
            searchListView.checkIfEmpty();
        };
        if (animator == null || !SharedConfig.animationsEnabled()) reveal.run();
        else animator.isRunning(reveal::run);
    }

    private void cancelSearchEmptyReveal() {
        searchEmptyRevealGeneration++;
        if (searchEmptyRevealRunnable != null && searchListView != null) {
            searchListView.removeCallbacks(searchEmptyRevealRunnable);
            searchEmptyRevealRunnable = null;
        }
        if (searchEmptyRevealLayout != null) {
            searchEmptyRevealLayout.removeListener();
            searchEmptyRevealLayout = null;
        }
        searchEmptyRevealReady = true;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.channelRecommendationsLoaded && args.length > 0
                && args[0] instanceof Number key && key.longValue() != 0) return;
        if (id == NotificationCenter.channelRecommendationsLoaded || id == NotificationCenter.dialogDeleted || id == NotificationCenter.dialogsNeedReload) {
            refreshChannels(true);
        } else if (id == NotificationCenter.reloadWebappsHints) {
            botsSearchAdapter.update(true);
        } else if (id == NotificationCenter.storiesListUpdated) {
            if (args[0] == hashtagSearchAdapter.list) {
                hashtagSearchAdapter.update(true);
            }
        }
    }

    @Override
    protected void invalidateBlur() {
        parent.invalidateGlass();
    }

    BlurredBackgroundDrawableViewFactory blurredBackgroundDrawableFactory;

    public void setBlurredBackgroundDrawableFactory(BlurredBackgroundDrawableViewFactory factory) {
        blurredBackgroundDrawableFactory = factory;
    }

    public void cancelEnterAnimation() {
    }

    public void showDownloads() {
        int position = viewPagerAdapter.getPositionForViewType(2);
        if (isDownloadsTab(position)) setPosition(position);
    }

    public int getPositionForType(int initialSearchType) {
        for (int i = 0; i < viewPagerAdapter.items.size(); i++) {
            if (viewPagerAdapter.items.get(i).type == ViewPagerAdapter.FILTER_TYPE &&  viewPagerAdapter.items.get(i).filterIndex == initialSearchType) {
                return i;
            }
        }
        return -1;
    }


    private RecyclerListView getRecyclerViewFromPage(View page) {
        if (page == null) {
            return null;
        } else if (page == searchContainer) {
            return searchListView;
        } else if (page == channelsSearchContainer) {
            return channelsSearchListView;
        } else if (page == botsSearchContainer) {
            return botsSearchListView;
        } else if (page == hashtagSearchContainer) {
            return hashtagSearchListView;
        } else if (page == downloadsContainer) {
            return downloadsContainer.recyclerListView;
        } else if (page == postsSearchContainer) {
            return postsSearchContainer.listView;
        } else if (page instanceof FilteredSearchView) {
            return ((FilteredSearchView) page).recyclerListView;
        }
        return null;
    }

    @Override
    public void capture(Canvas canvas, RectF position) {
        final View[] views = getViewPages();
        if (views == null) {
            return;
        }
        for (View view : views) {
            RecyclerListView listView = getRecyclerViewFromPage(view);
            if (listView != null) {
                Blur3Utils.captureRelativeParent(listView, canvas, position, listView, this);
            }
            if (view == searchContainer && noMediaFiltersSearchView.getVisibility() == VISIBLE) {
                Blur3Utils.captureRelativeParent(
                    noMediaFiltersSearchView.recyclerListView, canvas, position,
                    noMediaFiltersSearchView.recyclerListView, this);
            }
        }
    }

    private class ViewPagerAdapter extends ViewPagerFixed.Adapter {

        ArrayList<Item> items = new ArrayList<>();

        private final static int DIALOGS_TYPE = 0;
        private final static int CHANNELS_TYPE = 1;
        private final static int DOWNLOADS_TYPE = 2;
        private final static int FILTER_TYPE = 3;
        private final static int BOTS_TYPE = 4;
        private final static int PUBLIC_POSTS_TYPE = 5;
        private final static int POSTS_TYPE = 6;
        private final static int FIRST_FILTER_VIEW_TYPE = 7;

        public ViewPagerAdapter() {
            updateItems();
        }

        public void updateItems() {
            items.clear();
            items.add(new Item(DIALOGS_TYPE));
            if (communityId != 0) {
                return;
            }

            if (expandedPublicPosts) {
                items.add(new Item(PUBLIC_POSTS_TYPE));
            }
            items.add(new Item(CHANNELS_TYPE));
            items.add(new Item(BOTS_TYPE));
            items.add(new Item(POSTS_TYPE));
            if (!showOnlyDialogsAdapter) {
                Item item = new Item(FILTER_TYPE);
                item.filterIndex = 0;
                items.add(item);
                if (includeDownloads()) {
                    items.add(new Item(DOWNLOADS_TYPE));
                }
                item = new Item(FILTER_TYPE);
                item.filterIndex = 1;
                items.add(item);
                item = new Item(FILTER_TYPE);
                item.filterIndex = 2;
                items.add(item);
                item = new Item(FILTER_TYPE);
                item.filterIndex = 3;
                items.add(item);
                item = new Item(FILTER_TYPE);
                item.filterIndex = 4;
                items.add(item);
            }
        }

        @Override
        public CharSequence getItemTitle(int position) {
            if (items.get(position).type == DIALOGS_TYPE) {
                return getString(R.string.SearchAllChatsShort);
            } else if (items.get(position).type == CHANNELS_TYPE) {
                return getString(R.string.ChannelsTab);
            } else if (items.get(position).type == BOTS_TYPE) {
                return getString(R.string.AppsTab);
            } else if (items.get(position).type == POSTS_TYPE) {
                if (postsAreNew) {
                    return applyNewSpan(getString(R.string.SearchPosts));
                } else {
                    return getString(R.string.SearchPosts);
                }
            } else if (items.get(position).type == DOWNLOADS_TYPE) {
                return getString(R.string.DownloadsTabs);
            } else if (items.get(position).type == PUBLIC_POSTS_TYPE) {
                return getString(R.string.PublicPostsTabs);
            } else {
                return FiltersView.filters[items.get(position).filterIndex].getTitle();
            }
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        @Override
        public View createView(int viewType) {
            if (viewType == 1) {
                return searchContainer;
            } else if (viewType == 3) {
                return channelsSearchContainer;
            } else if (viewType == 4) {
                return botsSearchContainer;
            } else if (viewType == 5) {
                return hashtagSearchContainer;
            } else if (viewType == 2) {
                downloadsContainer = new SearchDownloadsContainer(parent, currentAccount);
                downloadsContainer.setPagesPaddings(pagesPaddingTop, pagesPaddingBottom);
                downloadsContainer.recyclerListView.setClipToPadding(false);
                downloadsContainer.recyclerListView.addOnScrollListener(new RecyclerView.OnScrollListener() {
                    @Override
                    public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                        super.onScrolled(recyclerView, dx, dy);
                        onPageScrolled(dx, dy);
                    }
                });
                downloadsContainer.recyclerListView.addEdgeEffectListener(SearchViewPager.this::invalidateBlur);
                downloadsContainer.setUiCallback(SearchViewPager.this);
                return downloadsContainer;
            } else if (viewType == 6) {
                return postsSearchContainer;
            } else {
                FilteredSearchView filteredSearchView = new FilteredSearchView(parent);
                filteredSearchView.setChatPreviewDelegate(chatPreviewDelegate);
                filteredSearchView.setUiCallback(SearchViewPager.this);
                filteredSearchView.setPagesPaddings(pagesPaddingTop, pagesPaddingBottom);
                if (blurredBackgroundDrawableFactory != null) {
                    filteredSearchView.setBlurredBackgroundDrawableFactory(blurredBackgroundDrawableFactory);
                }
                filteredSearchView.recyclerListView.setClipToPadding(false);
                filteredSearchView.recyclerListView.addOnScrollListener(new RecyclerView.OnScrollListener() {
                    @Override
                    public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                        super.onScrolled(recyclerView, dx, dy);
                        onPageScrolled(dx, dy);
                    }
                });
                filteredSearchView.recyclerListView.addEdgeEffectListener(SearchViewPager.this::invalidateBlur);
                return filteredSearchView;
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (items.get(position).type == DIALOGS_TYPE) {
                return 1;
            }
            if (items.get(position).type == CHANNELS_TYPE) {
                return 3;
            }
            if (items.get(position).type == BOTS_TYPE) {
                return 4;
            }
            if (items.get(position).type == DOWNLOADS_TYPE) {
                return 2;
            }
            if (items.get(position).type == PUBLIC_POSTS_TYPE) {
                return 5;
            }
            if (items.get(position).type == POSTS_TYPE) {
                return 6;
            }
            return FIRST_FILTER_VIEW_TYPE + items.get(position).filterIndex;
        }

        private int getPositionForViewType(int viewType) {
            for (int i = 0; i < getItemCount(); i++) {
                if (getItemViewType(i) == viewType) {
                    return i;
                }
            }
            return 0;
        }

        @Override
        public void bindView(View view, int position, int viewType) {
            if (view == channelsSearchContainer) {
                MessagesController.getInstance(currentAccount).getChannelRecommendations(0);
                if (channelsSearchAdapter.failedBothSearches()) channelsSearchAdapter.invalidateQuery();
            }
            search(view, position, lastSearchString, true);
        }

        private class Item {
            private final int type;
            int filterIndex;

            private Item(int type) {
                this.type = type;
            }
        }
    }

    @Override
    protected long getManualScrollDuration() {
        return 320L;
    }

    public interface ChatPreviewDelegate {
        void startChatPreview(RecyclerListView listView, DialogCell cell);
        void move(float dy);
        void finish();
    }

    public void onShown() {
        if (dialogsSearchAdapter == null) return;
        cancelSearchPage();
        cancelPendingSearchResultsEntrance();
        cancelSearchEmptyReveal();
        searchResultsEntering = false;
        if (!searchListView.isComputingLayout()) {
            searchListView.stopScroll();
            itemAnimator.endAnimations();
        }
        syncDialogsSearch(getCurrentView());
        dialogsSearchAdapter.resetFilter();
        if (searchListView.hasPendingAdapterUpdates()) {
            searchRows = null;
            dialogsSearchAdapter.notifyDataSetChanged();
        }
        if (dialogsSearchAdapter.getItemCount() == 0) {
            searchListView.checkIfEmpty();
        } else {
            View first = searchLayoutManager.findViewByPosition(0);
            if (searchLayoutManager.hasPendingScrollPosition()
                    || first != null && searchLayoutManager.getDecoratedTop(first) > searchListView.getPaddingTop() + 1) {
                searchListView.requestLayout();
            }
        }
    }
}
