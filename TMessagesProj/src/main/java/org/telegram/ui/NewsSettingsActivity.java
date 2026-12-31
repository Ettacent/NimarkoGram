/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;

import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.Cells.FeedPromptCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.TranslateAlert2;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;
import java.util.HashSet;

public class NewsSettingsActivity extends UniversalFragment implements NotificationCenter.NotificationCenterDelegate {

    public interface Delegate {
        void onNewsSettingsChanged();
        default void onNewsSettingsSaved(boolean sources) {}
    }

    private static final int ID_ARCHIVE = 1, ID_TRANSLATE = 2, ID_HIDDEN_PAGE = 3;
    private static final int ID_TRANSLATE_HEADER = 10, ID_GAP_TRANSLATE = 11, ID_GAP_LANGUAGES = 12, ID_TOP = 13;

    private static final long SLIDE_WAIT = 150;


    private static final int ISLAND_GAP = 14;

    private final Delegate delegate;
    private boolean changed, sourcesChanged, forYouChanged;

    private final ArrayList<TLGen_feed_InterestCategory> categories = new ArrayList<>();
    private final HashSet<Integer> interests = new HashSet<>(), savedInterests = new HashSet<>();
    private boolean categoriesLoaded;
    private final ArrayList<MessagesController.DialogFilter> folders = new ArrayList<>();
    private final HashSet<Integer> shownFolders = new HashSet<>();
    private org.telegram.ui.Components.TranslateAlert3.Header translateHeader;
    private final HashSet<String> skipped = new HashSet<>();
    private int hiddenCount;

    public NewsSettingsActivity(Delegate delegate) {
        this.delegate = delegate;
    }

    private NewsSettings.Owner settingsOwner;

    @Override
    public boolean onFragmentCreate() {
        settingsOwner = NewsSettings.Owner.capture(currentAccount);
        syncFolders();
        HashSet<String> skip = NewsSettings.getSkippedLanguages(currentAccount);
        if (skip != null) skipped.addAll(skip);
        else skipped.addAll(NewsSettings.defaultSkippedLanguages(currentAccount));
        loadHiddenCount();
        TLGen_feed_InterestCategories_interestCategories cachedInterests = NewsSettings.getInterests(currentAccount);
        if (cachedInterests != null) showInterests(cachedInterests);
        NewsSettings.load(currentAccount);
        loadCategories();
        getNotificationCenter().addObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.dialogFiltersUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.filterSettingsUpdated);
        getNotificationCenter().addObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().addObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        getNotificationCenter().addObserver(this, NotificationCenter.appConfigUpdated);
        return super.onFragmentCreate();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount || !canEditSettings()) return;
        if (id == NotificationCenter.dialogsNeedReload) {
            AndroidUtilities.cancelRunOnUIThread(refreshFolders);
            AndroidUtilities.runOnUIThread(refreshFolders);
            return;
        }
        if (id == NotificationCenter.dialogFiltersUpdated || id == NotificationCenter.filterSettingsUpdated
                || id == NotificationCenter.currentUserPremiumStatusChanged) {
            syncFolders();
            if (listView != null) listView.adapter.update(!isPaused);
            return;
        }
        if (id == NotificationCenter.appConfigUpdated) {
            if (listView != null) listView.adapter.update(!isPaused);
            return;
        }
        if (id != NotificationCenter.newsSettingsUpdated) return;
        if (args.length > 0 && args[0] == NewsSettings.HIDDEN_CHANGED) {
            int total = NewsSettings.hiddenTotal(currentAccount);
            if (total >= 0) {
                pendingHiddenCount = total;
                if (!isPaused) applyHiddenCount();
            } else if (args.length > 1) {
                loadHiddenCount();
            }
            return;
        }
        if (args.length > 0 && args[0] == NewsSettings.INTERESTS_CHANGED) {
            TLGen_feed_InterestCategories_interestCategories latest = NewsSettings.getInterests(currentAccount);
            if (latest != null && showInterests(latest) && listView != null) listView.adapter.update(true);
            return;
        }
        syncSelectedFolders();
        skipped.clear();
        HashSet<String> skip = NewsSettings.getSkippedLanguages(currentAccount);
        if (skip != null) skipped.addAll(skip);
        else skipped.addAll(NewsSettings.defaultSkippedLanguages(currentAccount));
        if (listView != null) listView.adapter.update(true);
    }

    private final Runnable refreshFolders = () -> {
        if (canEditSettings() && syncFolders() && listView != null) listView.adapter.update(!isPaused);
    };

    private boolean syncFolders() {
        if (!folders.isEmpty() && !NewsSettings.sourceFoldersReady(currentAccount)) return syncSelectedFolders();
        ArrayList<MessagesController.DialogFilter> available = NewsSettings.foldersWithChannels(currentAccount);
        if (available.isEmpty()) {
            for (MessagesController.DialogFilter filter : getMessagesController().getDialogFilters()) {
                if (NewsSettings.isSourceFolder(filter)) available.add(filter);
            }
        }
        NewsSettings.checkFolderEdits(currentAccount);
        boolean changed = !available.equals(folders);
        folders.clear();
        folders.addAll(available);
        return syncSelectedFolders() || changed;
    }

    private boolean syncSelectedFolders() {
        HashSet<Integer> selected = new HashSet<>();
        HashSet<Integer> filter = NewsSettings.getShownFolders(currentAccount);
        for (MessagesController.DialogFilter folder : folders) {
            if (filter.isEmpty() || filter.contains(folder.id)) selected.add(folder.id);
        }
        if (selected.equals(shownFolders)) return false;
        shownFolders.clear();
        shownFolders.addAll(selected);
        return true;
    }

    private int hiddenRead;

    private void loadHiddenCount() {
        int read = ++hiddenRead;
        long version = NewsSettings.hiddenVersion(currentAccount);
        TLMethod_feed_getHiddenChannels req = new TLMethod_feed_getHiddenChannels();
        req.offset = "";
        req.limit = 1;
        getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (read != hiddenRead || isFinished || !settingsOwner.current(currentAccount)) return;
            if (version != NewsSettings.hiddenVersion(currentAccount)) {
                if (hiddenCount == 0 && pendingHiddenCount < 0) loadHiddenCount();
                return;
            }
            if (error != null || !(response instanceof TLGen_feed_HiddenChannels)) return;
            int count = ((TLGen_feed_HiddenChannels) response).count;
            NewsSettings.acceptHiddenTotal(currentAccount, count);
            if (count == 0) NewsSettings.setHiddenChannels(currentAccount, new ArrayList<>());
            if (count == hiddenCount) return;
            hiddenCount = count;
            if (listView != null) listView.adapter.update(true);
        }));
    }

    private void loadCategories() {
        NewsSettings.InterestRead read = NewsSettings.readInterests(currentAccount);
        getConnectionsManager().sendRequest(new TLMethod_feed_getInterestCategories(), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (isFinished || !settingsOwner.current(currentAccount)) return;
            if (!(response instanceof TLGen_feed_InterestCategories_interestCategories)) return;
            TLGen_feed_InterestCategories_interestCategories result = NewsSettings.acceptInterests(currentAccount, read, (TLGen_feed_InterestCategories_interestCategories) response);
            if (result != null && showInterests(result) && listView != null) listView.adapter.update(true);
        }));
    }

    private boolean showInterests(TLGen_feed_InterestCategories_interestCategories result) {
        ArrayList<TLGen_feed_InterestCategory> ordered = NewsSettings.orderInterests(result.categories);
        HashSet<Integer> selected = new HashSet<>(result.selected);
        HashSet<Integer> available = new HashSet<>();
        for (TLGen_feed_InterestCategory category : ordered) available.add(category.id);
        selected.retainAll(available);
        boolean sameList = sameIds(ordered, categories);
        boolean untouched = interests.equals(savedInterests);
        if (sameList && categoriesLoaded && selected.equals(savedInterests)) return false;
        categories.clear();
        categories.addAll(ordered);
        interests.retainAll(available);
        if (untouched || interests.isEmpty()) {
            interests.clear();
            interests.addAll(selected);
        }
        savedInterests.clear();
        savedInterests.addAll(selected);
        categoriesLoaded = true;
        return true;
    }

    private static boolean sameIds(ArrayList<TLGen_feed_InterestCategory> a, ArrayList<TLGen_feed_InterestCategory> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            TLGen_feed_InterestCategory x = a.get(i), y = b.get(i);
            if (x.id != y.id || !TextUtils.equals(x.title, y.title) || !TextUtils.equals(x.emoji, y.emoji) || x.emoji_document_id != y.emoji_document_id) return false;
        }
        return true;
    }

    @Override
    protected boolean supportsListNotices() {
        return true;
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setOnItemLongClickListener((RecyclerListView.OnItemLongClickListenerExtended) null);
        listView.setItemAnimator(createItemAnimator());
        return fragmentView;
    }

    private DefaultItemAnimator createItemAnimator() {
        DefaultItemAnimator animator = new DefaultItemAnimator() {
            @Override
            public boolean animateRemove(RecyclerView.ViewHolder holder, ItemHolderInfo info) {
                View row = holder.itemView;
                float alpha = row.getAlpha();
                if (alpha <= 0f) {
                    resetAnimation(holder);
                    dispatchRemoveFinished(holder);
                    return false;
                }
                float offset = row.getTranslationY();
                boolean running = super.animateRemove(holder, info);
                if (running) {
                    row.setAlpha(alpha);
                    row.setTranslationY(offset);
                }
                return running;
            }

            @Override
            protected long getMoveAnimationDelay() {
                return SLIDE_WAIT;
            }
            @Override
            protected long getAddAnimationDelay(long removeDuration, long moveDuration, long changeDuration) {
                return (removeDuration > 0 ? SLIDE_WAIT : 0) + (moveDuration > 0 || changeDuration > 0 ? SLIDE_WAIT : 0);
            }
            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                if (listView != null) listView.invalidate();
            }
            @Override
            protected void onRemoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onRemoveAnimationUpdate(holder);
                if (listView != null) listView.invalidate();
            }
            @Override
            protected void onAddAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onAddAnimationUpdate(holder);
                if (listView != null) listView.invalidate();
            }
            @Override
            protected void onChangeAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onChangeAnimationUpdate(holder);
                if (listView != null) listView.invalidate();
            }
        };
        animator.setSupportsChangeAnimations(false);
        animator.setDelayAnimations(true);
        animator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        animator.setDurations(350);
        animator.setRemoveDuration(SLIDE_WAIT);
        return animator;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.NewsSettings);
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asSpace(ID_TOP, 0));
        if (categoriesLoaded && !categories.isEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NewsSettingsInterests)));
            FeedPromptCell.Prompt block = chipBlock("interests");
            for (TLGen_feed_InterestCategory category : categories) {
                FeedPromptCell.ChipSpec chip = new FeedPromptCell.ChipSpec(String.valueOf(category.id), category.title, category.emoji);
                chip.emojiDocumentId = category.emoji_document_id;
                block.chips.add(chip);
                if (interests.contains(category.id)) block.selected.add(chip.id);
            }
            block.onChip = id -> {
                if (!canEditSettings()) return;
                int categoryId = Integer.parseInt(id);
                if (categories.stream().noneMatch(category -> category.id == categoryId)) return;
                if (!savedInterests.isEmpty() && interests.size() == 1 && interests.contains(categoryId)) return;
                if (!interests.remove(categoryId)) interests.add(categoryId);
                listView.adapter.update(true);
            };
            items.add(FeedPromptCell.Factory.of(block));
            items.add(UItem.asShadow(getString(R.string.NewsSettingsInterestsInfo)));
        }

        final boolean translationAllowed = getMessagesController().newsTranslationAllowed();
        boolean translate = translationAllowed && NewsSettings.isTranslateEnabled(currentAccount);
        if (translationAllowed) {
            items.add(UItem.asCustom(ID_TRANSLATE_HEADER, translateHeader()));
            items.add(UItem.asCheck(ID_TRANSLATE, getString(R.string.NewsSettingsTranslatePosts)).setChecked(translate));
            items.add(UItem.asSpace(translate ? ID_GAP_LANGUAGES : ID_GAP_TRANSLATE, AndroidUtilities.dp(ISLAND_GAP)));
        }
        if (translate) {
            items.add(UItem.asHeader(getString(R.string.NewsTranslateSkip)));
            FeedPromptCell.Prompt block = chipBlock("languages");
            NewsActivity.addDontTranslateChips(block, currentAccount, skipped);
            block.onChip = code -> {
                if (!canEditSettings() || !getMessagesController().newsTranslationAllowed()) return;
                if (code.equals(NewsTranslator.target(currentAccount))) return;
                if (NewsActivity.CHIP_MORE.equals(code)) {
                    NewsLanguageMenu.showMulti(this, FeedPromptCell.lastChip, NewsTranslator.target(currentAccount), skipped, set -> {
                        if (!canEditSettings() || !getMessagesController().newsTranslationAllowed()) return;
                        skipped.clear();
                        skipped.addAll(set);
                        NewsSettings.setSkippedLanguages(currentAccount, skipped);
                        forYouChanged = true;
                        changed();
                    });
                    return;
                }
                if (!skipped.remove(code)) skipped.add(code);
                NewsSettings.setSkippedLanguages(currentAccount, skipped);
                forYouChanged = true;
                changed();
            };
            items.add(FeedPromptCell.Factory.of(block));
            items.add(UItem.asSpace(ID_GAP_TRANSLATE, AndroidUtilities.dp(ISLAND_GAP)));
        }

        items.add(UItem.asCheck(ID_ARCHIVE, getString(R.string.NewsSettingsIncludeArchive)).setChecked(NewsSettings.includesArchive(currentAccount)));
        items.add(UItem.asShadow(getString(R.string.NewsSettingsIncludeArchiveInfo)));

        if (!folders.isEmpty()) {
            items.add(UItem.asHeader(getString(R.string.NewsSettingsFolders)));
            FeedPromptCell.Prompt block = chipBlock("folders");
            for (MessagesController.DialogFilter folder : folders) {
                block.chips.add(new FeedPromptCell.ChipSpec(String.valueOf(folder.id), folder.name, null));
                if (shownFolders.contains(folder.id)) block.selected.add(String.valueOf(folder.id));
            }
            block.onChip = id -> {
                if (!canEditSettings()) return;
                int folderId = Integer.parseInt(id);
                if (folders.stream().noneMatch(folder -> folder.id == folderId)) return;
                if (shownFolders.contains(folderId) && shownFolders.size() == 1) return;
                if (!shownFolders.remove(folderId)) shownFolders.add(folderId);
                saveFolders();
                changed();
            };
            items.add(FeedPromptCell.Factory.of(block));
            items.add(UItem.asShadow(getString(R.string.NewsSettingsFoldersInfo)));
        }

        if (hiddenCount > 0) {
            items.add(UItem.asSettingsCell(ID_HIDDEN_PAGE, getString(R.string.NewsSettingsHidden), String.valueOf(hiddenCount)));
            items.add(UItem.asShadow(getString(R.string.NewsSettingsHiddenInfo)));
        }
    }

    private View translateHeader() {
        if (translateHeader == null) {
            translateHeader = new org.telegram.ui.Components.TranslateAlert3.Header(getContext(), getResourceProvider()) {
                @Override
                public void updateColors() {
                    super.updateColors();
                    text1View.setTextColor(org.telegram.ui.ActionBar.Theme.getColor(org.telegram.ui.ActionBar.Theme.key_windowBackgroundWhiteBlueHeader, getResourceProvider()));
                }
            };
            for (android.widget.TextView tv : new android.widget.TextView[] {translateHeader.text1View, translateHeader.text2View}) {
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 15);
                tv.setTypeface(AndroidUtilities.bold());
            }
            translateHeader.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(15), AndroidUtilities.dp(21), AndroidUtilities.dp(4));
            translateHeader.setLayoutParams(new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        String target = NewsTranslator.target(currentAccount);
        String name = TranslateAlert2.languageNameCapital(target);
        translateHeader.set(getString(R.string.NewsSettingsTranslateTo) + " ", name == null ? target : name, null,
            v -> showTargetLanguages(translateHeader.layout2), false, null, null);
        translateHeader.imageView.setImageResource(NewsIcons.solar(getContext(), R.drawable.arrows_select, R.drawable.ng_news_language_select_solar));
        translateHeader.updateColors();
        return translateHeader;
    }

    private void showTargetLanguages(View anchor) {
        NewsLanguageMenu.showSingle(this, translateHeader != null ? translateHeader.layout2 : anchor, NewsTranslator.target(currentAccount), this::setTarget);
    }

    private boolean canEditSettings() {
        return !isFinished && (settingsOwner == null || settingsOwner.current(currentAccount));
    }

    private void setTarget(String code) {
        if (!canEditSettings() || !getMessagesController().newsTranslationAllowed()) return;
        NewsSettings.setTranslateTarget(currentAccount, code);
        forYouChanged = true;
        changed();
    }

    private void saveFolders() {
        HashSet<Integer> offered = new HashSet<>();
        for (MessagesController.DialogFilter folder : folders) offered.add(folder.id);
        NewsSettings.setFolders(currentAccount, offered, shownFolders);
        sourcesChanged = true;
    }

    private static FeedPromptCell.Prompt chipBlock(String key) {
        FeedPromptCell.Prompt block = new FeedPromptCell.Prompt("settings_" + key, key);
        block.bare = true;
        return block;
    }

    private void changed() {
        changed = true;
        listView.adapter.update(true);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (!canEditSettings()) return;
        final int id = item.id;
        if (id == ID_HIDDEN_PAGE) {
            NewsHiddenChannelsActivity child = new NewsHiddenChannelsActivity(hiddenCount, count -> {
                if (!canEditSettings()) return;
                changed = true;
                pendingHiddenCount = count;
                if (!isPaused) applyHiddenCount();
            });
            child.setCurrentAccount(currentAccount);
            presentFragment(child);
            return;
        }
        if (id == ID_ARCHIVE) {
            NewsSettings.setIncludesArchive(currentAccount, !NewsSettings.includesArchive(currentAccount));
            sourcesChanged = true;
        } else if (id == ID_TRANSLATE) {
            if (!getMessagesController().newsTranslationAllowed()) return;
            boolean enable = !NewsSettings.isTranslateEnabled(currentAccount);
            if (enable && NewsSettings.getSkippedLanguages(currentAccount) == null) {
                skipped.clear();
                skipped.addAll(NewsSettings.defaultSkippedLanguages(currentAccount));
            }
            NewsSettings.setTranslate(currentAccount, true, enable);
            forYouChanged = true;
        } else {
            return;
        }
        changed = true;
        listView.adapter.update(true);
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }

    private int pendingHiddenCount = -1;
    private long hiddenCountGeneration;

    @Override
    public void onResume() {
        super.onResume();
        if (settingsOwner != null && canEditSettings() && syncFolders() && listView != null) listView.adapter.update(false);
        applyHiddenCount();
    }

    private void applyHiddenCount() {
        final int now = pendingHiddenCount;
        pendingHiddenCount = -1;
        if (now < 0) return;
        long generation = ++hiddenCountGeneration;
        if (now == hiddenCount) return;
        AndroidUtilities.runOnUIThread(() -> {
            if (!canEditSettings() || generation != hiddenCountGeneration) return;
            hiddenCount = now;
            if (listView != null) listView.adapter.update(true);
        }, now == 0 ? 320 : 0);
    }

    @Override
    public void onFragmentDestroy() {
        AndroidUtilities.cancelRunOnUIThread(refreshFolders);
        getNotificationCenter().removeObserver(this, NotificationCenter.newsSettingsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogFiltersUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.filterSettingsUpdated);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().removeObserver(this, NotificationCenter.currentUserPremiumStatusChanged);
        getNotificationCenter().removeObserver(this, NotificationCenter.appConfigUpdated);
        super.onFragmentDestroy();
        if (settingsOwner == null || !settingsOwner.current(currentAccount)) return;
        final boolean interestsChanged = categoriesLoaded && !interests.isEmpty() && !interests.equals(savedInterests);
        final boolean sources = sourcesChanged;
        final boolean anyChange = changed || interestsChanged;
        if (anyChange && delegate != null) delegate.onNewsSettingsChanged();
        final int account = currentAccount;
        final Delegate delegate = this.delegate;
        final int[] left = {1};
        final boolean[] failed = {false};
        final Utilities.Callback<Boolean> done = ok -> {
            if (!ok) failed[0] = true;
            if (--left[0] == 0 && !failed[0] && anyChange && delegate != null) delegate.onNewsSettingsSaved(sources);
        };
        if (interestsChanged) {
            left[0]++;
            TLMethod_feed_setInterestCategories req = new TLMethod_feed_setInterestCategories();
            req.category_ids.addAll(interests);
            long version = NewsSettings.beginInterests(account);
            ConnectionsManager.getInstance(account).sendRequest(req, NewsSettings.withCancellation((response, error) ->
                    AndroidUtilities.runOnUIThread(() -> {
                        if (!settingsOwner.current(account)) return;
                        boolean ok = error == null && TLGen_Bool.boolTrue.is(response);
                        done.run(NewsSettings.finishInterests(account, version, req.category_ids, ok) && ok);
                    })));
        }
        if (sources) {
            left[0]++;
            NewsSettings.saveSources(account, done);
        }
        if (forYouChanged) {
            left[0]++;
            if (getMessagesController().newsTranslationAllowed()) {
                NewsSettings.saveForYou(account, done);
            } else {
                NewsSettings.cancelForYouEdit(account);
                done.run(false);
            }
        }
        done.run(true);
    }
}
