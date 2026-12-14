/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.AnimatedFloat;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.ListView.AdapterWithDiffUtils;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.SettingsActivity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import app.nimarkogram.messenger.distribution.ClientPlugins;
import app.nimarkogram.messenger.distribution.ClientRelays;
import app.nimarkogram.messenger.distribution.ClientUpdates;
import app.nimarkogram.messenger.infocards.preferences.InfoCardsPreferencesActivity;
import app.nimarkogram.messenger.utils.AppRestartHelper;

import me.vkryl.android.animator.BoolAnimator;

public class MainPreferencesActivity extends BasePreferencesActivity {

    public static final int ID_GENERAL      = 1;
    public static final int ID_APPEARANCE   = 2;
    public static final int ID_CHATS        = 3;
    public static final int ID_CAMERA       = 4;
    public static final int ID_PRIVACY      = 6;

    public static final int ID_RESTART      = 10;

    public static final int ID_PLUGINS        = 20;
    public static final int ID_DEBUG          = 21;
    private static final int ID_EXPERIMENTAL   = 22;
    public static final int ID_NIMARKO_MEDIA  = 23;
    public static final int ID_BANNERS        = 25;
    public static final int ID_UPDATES        = 26;
    public static final int ID_WSBYPASS       = 27;
    public static final int ID_TEXTANIM       = 28;
    public static final int ID_PILLSTACK      = 29;
    public static final int ID_SOURCE_CODE    = 30;

    public static final int ID_ABOUT = 31;
    private static final int ID_HEADER = 32;
    private static final int ID_CHANNEL = 33;
    private SettingsHome home;
    private int channelRequest;
    private int channelGeneration;
    private Runnable channelTimeout;
    private UniversalRecyclerView resultsList;
    private FrameLayout searchPanel;
    private static final int SEARCH_DELAY_MS = 150;
    private static final int PAGE_DURATION_MS = 180;
    private final BoolAnimator searchPage = new BoolAnimator(0,
            (id, factor, fraction, animator) -> applySearchProgress(),
            new AccelerateDecelerateInterpolator(), PAGE_DURATION_MS);
    private String displayedQuery = "";
    private List<SettingsSearchIndex.Entry> matches = Collections.emptyList();

    private static final String SOURCE_REPOSITORY_URL = "https://github.com/Ettacent/NimarkoGram";
    private static final int SEARCH_MENU_ID = 1000;

    private boolean searching;
    private String searchQuery = "";
    private String searchText = "";
    private ActionBarMenuItem searchItem;
    private Runnable searchRefresh;

    static UItem category(BaseFragment owner, int id, IconBackgroundColors colors, int icon, int title, int subtitle, String alias) {
        return SettingsActivity.SettingCell.Factory.of(
                        id, colors.top, colors.bottom, icon,
                        LocaleController.getString(title),
                        subtitle == 0 ? null : LocaleController.getString(subtitle))
                .setLinkAlias(alias, owner);
    }

    @Override
    public View createView(Context context) {
        releaseHome();
        home = new SettingsHome(this, context, this::openChannel);
        actionBar.setUseContainerForTitles();
        View view = super.createView(context);
        home.bindScroll(listView);
        ActionBarMenu menu = actionBar.createMenu();
        searchItem = menu.addItem(SEARCH_MENU_ID, R.drawable.outline_header_search)
                .setIsSearchField(true);
        final ActionBarMenuItem fieldOwner = searchItem;
        searchItem.setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public float getSearchTransitionProgress() {
                return searchItem == fieldOwner ? searchPage.getFloatValue() : -1f;
            }

            @Override
            public void onSearchExpand() {
                if (searchItem == fieldOwner) setSearching(true);
            }

            @Override
            public void onSearchCollapse() {
                if (searchItem == fieldOwner) setSearching(false);
            }

            @Override
            public void onTextChanged(EditText editText) {
                if (!searching || searchItem != fieldOwner || editText != fieldOwner.getSearchField()) return;
                searchText = editText.getText().toString();
                String query = SettingsSearchIndex.normalize(searchText);
                if (TextUtils.equals(query, searchQuery)) return;
                searchQuery = query;
                refreshSearch();
            }
        });
        searchItem.setSearchFieldHint(LocaleController.getString(R.string.NM_SettingsSearchHint));
        searchItem.setContentDescription(LocaleController.getString(R.string.Search));
        createSearchPanel((FrameLayout) view);
        return view;
    }

    @Override
    public void fillItems(ArrayList<UItem> arrayList, UniversalAdapter universalAdapter) {
        if (home != null) {
            arrayList.add(UItem.asCustomShadow(home.header, -2).setId(ID_HEADER));
        }
        fillCategories(arrayList);
        if (home != null && channelAvailable()) {
            arrayList.add(UItem.asCustomShadow(home.footer, -2).setId(ID_CHANNEL));
        }
    }

    private void fillCategories(ArrayList<UItem> arrayList) {
        arrayList.add(category(this, ID_GENERAL, IconBackgroundColors.BLUE,
                R.drawable.msg_settings_solar, R.string.NM_Cat_General, R.string.NM_OverviewGeneral, "nimarko_general"));
        arrayList.add(category(this, ID_APPEARANCE, IconBackgroundColors.PURPLE,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_OverviewAppearance, "nimarko_appearance"));
        arrayList.add(category(this, ID_CHATS, IconBackgroundColors.BLUE_DEEP,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.NM_OverviewChats, "nimarko_chats"));
        arrayList.add(UItem.asShadow(null));
        arrayList.add(category(this, ID_PRIVACY, IconBackgroundColors.GREEN,
                R.drawable.msg_secret_solar, R.string.NM_Cat_Privacy, R.string.NM_OverviewPrivacy, "nimarko_privacy"));
        arrayList.add(category(this, ID_WSBYPASS, IconBackgroundColors.BLUE_DEEP,
                R.drawable.msg_satellite_solar, R.string.NM_WSB_Title, R.string.NM_OverviewBypass, "nimarko_wsbypass"));
        arrayList.add(UItem.asShadow(null));
        if (ClientPlugins.supported()) {
            arrayList.add(category(this, ID_PLUGINS, IconBackgroundColors.PURPLE,
                    R.drawable.msg_plugins, R.string.Plugins, R.string.NM_OverviewPlugins, "nimarko_plugins"));
        } else {
            arrayList.add(category(this, ID_PILLSTACK, IconBackgroundColors.PURPLE,
                    R.drawable.wallet_apps, R.string.NM_CARDS_Title, R.string.NM_OverviewCards, "nimarko_infocards"));
        }
        arrayList.add(category(this, ID_ABOUT, IconBackgroundColors.BLUE,
                R.drawable.msg_info_solar, R.string.NM_About, R.string.NM_OverviewAbout, "nimarko_about"));
        arrayList.add(UItem.asShadow(null));
    }

    private static final class SearchHeading extends UItem {
        SearchHeading(CharSequence label) {
            super(UniversalAdapter.VIEW_TYPE_HEADER);
            text = label;
        }

        @Override
        public boolean compare(AdapterWithDiffUtils.Item item) {
            return item instanceof SearchHeading;
        }
    }

    private void fillSearchItems(ArrayList<UItem> items) {
        if (displayedQuery.isEmpty()) {
            items.add(new SearchHeading(LocaleController.getString(R.string.NM_SettingsQuickAccess)));
            fillCategories(items);
            return;
        }
        if (matches.isEmpty()) {
            items.add(UItem.asCenterShadow(LocaleController.getString(R.string.NM_SettingsSearchNoResults)));
            return;
        }

        items.add(new SearchHeading(LocaleController.getString(R.string.Search) + " · "
                + LocaleController.formatNumber(matches.size(), ' ')));
        for (SettingsSearchIndex.Entry entry : matches) {
            String[] path = entry.path();
            String description;
            if (entry.screen == SettingsSearchIndex.ACTION_CHANNEL) {
                description = "@" + SettingsLinks.CHANNEL;
            } else if ((entry.itemId == 0 || entry.section) && entry.summaryRes != 0) {
                description = entry.summary();
            } else if (path == null || path.length == 0) {
                description = LocaleController.getString(R.string.Settings);
            } else if (path.length == 1 || TextUtils.equals(path[0], path[1])) {
                description = path[0];
            } else {
                description = TextUtils.join(LocaleController.isRTL ? " ‹ " : " › ", path);
            }
            IconBackgroundColors colors = searchColors(entry.screen);
            int icon = entry.iconRes == 0 ? R.drawable.msg_settings_solar : entry.iconRes;
            CharSequence title = AndroidUtilities.generateSearchName(entry.title(), null, displayedQuery);
            UItem row = SettingsActivity.SettingCell.Factory.of(entry.guid, colors.top, colors.bottom, icon, title, description);
            row.object = entry;
            if (title instanceof Spanned text
                    && text.nextSpanTransition(-1, text.length(), Object.class) < text.length()) {
                row.object2 = displayedQuery;
            }
            items.add(row);
        }
    }

    private static IconBackgroundColors searchColors(int screen) {
        return switch (screen) {
            case SettingsSearchIndex.SCREEN_APPEARANCE, SettingsSearchIndex.SCREEN_PLUGINS,
                    SettingsSearchIndex.SCREEN_PLUGIN_SETTINGS, SettingsSearchIndex.SCREEN_TEXT_ANIMATION,
                    SettingsSearchIndex.SCREEN_INFO_CARDS -> IconBackgroundColors.PURPLE;
            case SettingsSearchIndex.SCREEN_CHATS, SettingsSearchIndex.SCREEN_BYPASS,
                    SettingsSearchIndex.SCREEN_MEDIA, SettingsSearchIndex.SCREEN_MESSAGE_MENU,
                    SettingsSearchIndex.SCREEN_MESSAGE_MENU_ITEMS, SettingsSearchIndex.SCREEN_MESSAGE_MENU_ORDER,
                    SettingsSearchIndex.SCREEN_MESSAGE_FILTERS -> IconBackgroundColors.BLUE_DEEP;
            case SettingsSearchIndex.SCREEN_CAMERA, SettingsSearchIndex.SCREEN_ROUND_VIDEO -> IconBackgroundColors.CYAN;
            case SettingsSearchIndex.SCREEN_PRIVACY -> IconBackgroundColors.GREEN;
            case SettingsSearchIndex.SCREEN_BANNERS, SettingsSearchIndex.ACTION_RESTART -> IconBackgroundColors.ORANGE;
            case SettingsSearchIndex.SCREEN_ADVANCED -> IconBackgroundColors.GRAY;
            default -> IconBackgroundColors.BLUE;
        };
    }

    private final class SearchAnimator extends DefaultItemAnimator {
        private static final TimeInterpolator EXIT = new AccelerateInterpolator();

        SearchAnimator(RecyclerView list) {
            setSupportsChangeAnimations(false);
            setDelayAnimations(false);
            setRemoveDuration(60);
            setMoveDuration(160);
            setAddDuration(116);
            setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            setMoveInterpolator(new AccelerateDecelerateInterpolator());
            listenToAnimationUpdates(list::invalidate);
        }

        @Override
        public TimeInterpolator getRemoveInterpolator() {
            return EXIT;
        }

        private long exitDelay(View view) {
            if (view instanceof SettingsActivity.SettingCell && !displayedQuery.isEmpty() && matches.isEmpty()) {
                return getRemoveDuration();
            }
            for (MoveInfo move : mPendingMoves) {
                if (crosses(move, view)) return 0;
            }
            return Math.min(104, Math.max(0, view.getTop()) * 18L / AndroidUtilities.dp(60));
        }

        private static boolean crosses(MoveInfo move, View view) {
            return Math.min(move.fromY, move.toY) < view.getBottom()
                    && Math.max(move.fromY, move.toY) + move.holder.itemView.getHeight() > view.getTop();
        }

        @Override
        public void runPendingAnimations() {
            setMoveDelay(mPendingRemovals.isEmpty() ? 0 : getRemoveDuration());
            super.runPendingAnimations();
        }

        @Override
        protected void animateRemoveImpl(RecyclerView.ViewHolder holder) {
            super.animateRemoveImpl(holder, exitDelay(holder.itemView));
        }

        @Override
        public void animateAddImpl(RecyclerView.ViewHolder holder, long delay) {
            View view = holder.itemView;
            for (RecyclerView.ViewHolder removed : mRemoveAnimations) {
                View old = removed.itemView;
                int inset = view instanceof SettingsActivity.SettingCell && old instanceof SettingsActivity.SettingCell
                        ? 0 : AndroidUtilities.dp(6);
                if (view.getTop() + inset < old.getBottom() && view.getBottom() - inset > old.getTop()) {
                    delay = Math.max(delay, old.animate().getStartDelay() + getRemoveDuration());
                }
            }
            for (MoveInfo move : currentMoves) {
                if (crosses(move, view)) delay = Math.max(delay, getMoveDelay() + getMoveDuration());
            }
            super.animateAddImpl(holder, delay);
        }
    }

    private final class SearchResultsList extends UniversalRecyclerView {
        private final AnimatedFloat backgroundAlpha = new AnimatedFloat(this, 140, CubicBezierInterpolator.DEFAULT);
        private final AnimatedFloat cardBottom = new AnimatedFloat(this, 180, new AccelerateDecelerateInterpolator());
        private final AnimatedFloat gaps = new AnimatedFloat(this, 180, new AccelerateDecelerateInterpolator());
        private final RectF card = new RectF();
        private final ArrayList<RectF> dividers = new ArrayList<>();
        private int dividerCount;

        SearchResultsList() {
            super(MainPreferencesActivity.this, (items, adapter) -> fillSearchItems(items),
                    (item, view, position, x, y) -> {
                        if (canUseResults() && view.getParent() == resultsList
                                && resultsList.getChildAdapterPosition(view) == position) {
                            MainPreferencesActivity.this.onClick(item, view, position, x, y);
                        }
                    }, null);
            layoutManager = new LinearLayoutManager(getContext()) {
                @Override
                public boolean supportsPredictiveItemAnimations() {
                    return false;
                }
            };
            setLayoutManager(layoutManager);
            setItemAnimator(new SearchAnimator(this));
            setSections(true);
            setTranslateSelector(true);
            adapter.setApplyBackground(false);
            setClipToPadding(false);
        }

        private float measureCardBottom(boolean quick) {
            if (quick) dividerCount = 0;
            float bottom = 0;
            int count = layoutManager.getChildCount();
            for (int i = 0; i < count; i++) {
                View row = layoutManager.getChildAt(i);
                if (!UniversalAdapter.isShadow(getChildViewHolder(row).getItemViewType())) {
                    bottom = row.getBottom();
                } else if (quick && i + 1 < count) {
                    if (dividerCount == dividers.size()) dividers.add(new RectF());
                    dividers.get(dividerCount++).set(0, row.getTop(), 0, row.getBottom());
                }
            }
            return Math.min(bottom, getHeight() + AndroidUtilities.dp(16));
        }

        @Override
        public void drawSectionsBackgrounds(Canvas canvas) {
            boolean quick = displayedQuery.isEmpty();
            boolean filled = quick || !matches.isEmpty();
            boolean animate = isAnimating();
            float alpha = backgroundAlpha.set(filled, !animate);
            float split = gaps.set(quick, !animate);
            float edge = filled ? cardBottom.set(measureCardBottom(quick), !animate) : cardBottom.getValue();
            if (!animate) {
                super.drawSectionsBackgrounds(canvas);
                return;
            }

            int padding = AndroidUtilities.dp(12), radius = AndroidUtilities.dp(16);
            card.set(padding, padding, getWidth() - padding, edge);
            float topRadius = radius;
            for (int i = 0; i < dividerCount && split > 0; i++) {
                RectF divider = dividers.get(i);
                if (divider.top >= edge) break;
                if (divider.top <= card.top) continue;
                card.bottom = divider.top;
                drawSectionBackgroundRect(canvas, card, topRadius, radius * split, alpha);
                topRadius = radius * split;
                card.top = divider.top + divider.height() * split;
            }
            card.bottom = edge;
            if (card.top < edge) drawSectionBackgroundRect(canvas, card, topRadius, radius, alpha);
        }
    }

    private void createSearchPanel(FrameLayout root) {
        Context context = root.getContext();
        searchPanel = new FrameLayout(context) {
            @Override
            public boolean onInterceptTouchEvent(android.view.MotionEvent event) {
                if (this != searchPanel || !canUseResults()) return true;
                return super.onInterceptTouchEvent(event);
            }
        };
        searchPanel.setClickable(true);
        searchPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchPanel.setVisibility(View.INVISIBLE);
        searchPanel.setAlpha(0f);
        resultsList = new SearchResultsList();
        searchPanel.addView(resultsList, new FrameLayout.LayoutParams(-1, -1));
        root.addView(searchPanel, new FrameLayout.LayoutParams(-1, -1));
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    private boolean canUseResults() {
        return searching && !isPaused() && !isFinished && isLastFragment() && searchPage.getFloatValue() == 1f
                && searchRefresh == null && resultsList != null
                && !resultsList.hasPendingAdapterUpdates() && !resultsList.isAnimating();
    }

    private boolean canAnimateSearch() {
        return searchPanel.isAttachedToWindow() && listView.isLaidOut() && SharedConfig.animationsEnabled()
                && (android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled());
    }

    private void setSearching(boolean open) {
        if (searchPanel == null || searching == open) return;
        cancelSearchRefresh();
        cancelChannelRequest();
        stopList(listView);
        cancelListTouch(resultsList);
        boolean reversing = open && searchPage.getFloatValue() > 0f;
        searching = open;
        searchItem.getSearchContainer().setImportantForAccessibility(open
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (open) {
            if (reversing) {
                EditText field = searchItem.getSearchField();
                field.setText(searchText);
                field.setSelection(field.length());
                refreshSearch();
            } else {
                showResults(findMatches(), false, true);
            }
        }
        listView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        searchPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        searchPage.setValue(open, canAnimateSearch());
        applySearchProgress();
    }

    private static void stopList(UniversalRecyclerView list) {
        cancelListTouch(list);
        if (list.getItemAnimator() != null) list.getItemAnimator().endAnimations();
    }

    private static void cancelListTouch(UniversalRecyclerView list) {
        list.stopScroll();
        list.cancelClickRunnables(true);
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row.isPressed()) row.setPressed(false);
        }
    }

    private void applySearchProgress() {
        if (searchPanel == null || listView == null || searchItem == null) return;
        float progress = searchPage.getFloatValue();
        searchItem.updateSearchTransitionProgress();
        float distance = AndroidUtilities.dp(8);
        float homeAlpha = Math.max(0f, 1f - 2f * progress);
        float searchAlpha = Math.max(0f, 2f * progress - 1f);
        listView.setVisibility(homeAlpha > 0f ? View.VISIBLE : View.INVISIBLE);
        listView.setAlpha(homeAlpha);
        listView.setTranslationY(-distance * (1f - homeAlpha));
        searchPanel.setVisibility(progress > 0f || searching ? View.VISIBLE : View.INVISIBLE);
        searchPanel.setAlpha(searchAlpha);
        resultsList.setTranslationY(distance * (1f - searchAlpha));
        if (searching && progress == 1f) {
            searchPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        } else if (!searching && progress == 0f) {
            listView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            EditText field = searchItem.getSearchField();
            if (field.hasFocus()) {
                field.clearFocus();
                AndroidUtilities.hideKeyboard(field);
            }
            searchText = "";
            searchQuery = "";
            stopList(resultsList);
        }
    }

    @Override
    public androidx.core.view.WindowInsetsCompat onInsetsInternal(View view, androidx.core.view.WindowInsetsCompat insets) {
        if (searchPanel != null && view == fragmentView) {
            int bottom = AndroidUtilities.getDefaultWindowInsets(insets, true).bottom;
            if (bottom != searchPanel.getPaddingBottom()) searchPanel.setPadding(0, 0, 0, bottom);
        }
        return super.onInsetsInternal(view, insets);
    }

    private List<SettingsSearchIndex.Entry> findMatches() {
        return searchQuery.isEmpty() ? Collections.emptyList()
                : SettingsSearchIndex.search(searchQuery, currentAccount);
    }

    private void showResults(List<SettingsSearchIndex.Entry> next, boolean animateRows, boolean resetPosition) {
        displayedQuery = searchQuery;
        matches = next;
        resultsList.adapter.update(animateRows);
        if (resetPosition) resultsList.layoutManager.scrollToPositionWithOffset(0, 0);
    }

    private void refreshSearch() {
        if (resultsList == null || !searching) return;
        cancelChannelRequest();
        cancelSearchRefresh();
        UniversalRecyclerView host = resultsList;
        cancelListTouch(host);
        if (displayedQuery.equals(searchQuery)) return;
        searchRefresh = new Runnable() {
            @Override
            public void run() {
                if (searchRefresh != this || resultsList != host || !searching || isPaused() || isFinished) return;
                if (host.isComputingLayout() || searchPage.getFloatValue() < 1f
                        || (!searchQuery.isEmpty() && host.isAnimating() && canAnimateSearch())) {
                    host.postOnAnimation(this);
                    return;
                }
                searchRefresh = null;
                boolean animate = canAnimateSearch() && host.isLaidOut();
                if (host.isAnimating()) stopList(host);
                showResults(findMatches(), animate, true);
            }
        };
        if (searchQuery.isEmpty()) host.postOnAnimation(searchRefresh);
        else host.postDelayed(searchRefresh, SEARCH_DELAY_MS);
    }

    private void cancelSearchRefresh() {
        if (resultsList == null || searchRefresh == null) return;
        resultsList.removeCallbacks(searchRefresh);
        searchRefresh = null;
    }

    private void stopHomeWork() {
        cancelSearchRefresh();
        cancelChannelRequest();
        if (listView != null) stopList(listView);
        if (resultsList != null) stopList(resultsList);
    }

    private void releaseHome() {
        stopHomeWork();
        searchItem = null;
        searchText = "";
        searchPage.forceValue(false, 0f);
        resultsList = null;
        displayedQuery = "";
        matches = Collections.emptyList();
        searchPanel = null;
        searching = false;
        searchQuery = "";
        home = null;
    }

    @Override
    public void clearViews() {
        releaseHome();
        super.clearViews();
    }

    @Override
    public void onFragmentDestroy() {
        releaseHome();
        super.onFragmentDestroy();
    }

    @Override
    public boolean hasHeaderCell() {
        return true;
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> result = super.getThemeDescriptions();
        ThemeDescription.ThemeDescriptionDelegate colors = () -> {
            if (home != null) home.updateColors();
        };
        for (int color : new int[]{Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundGray,
                Theme.key_windowBackgroundWhiteBlackText, Theme.key_windowBackgroundWhiteGrayText,
                Theme.key_windowBackgroundWhiteBlueText, Theme.key_listSelector}) {
            result.add(new ThemeDescription(null, 0, null, null, null, colors, color));
        }
        return result;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (searching && resultsList != null) {
            cancelSearchRefresh();
            showResults(findMatches(), false, !displayedQuery.equals(searchQuery));
            applySearchProgress();
        }
        if (home != null) home.updateColors();
    }

    @Override
    public void onPause() {
        searchPage.setValue(searching, false);
        stopHomeWork();
        super.onPause();
    }

    static void openAction(BaseFragment owner, int action) {
        switch (action) {
            case ID_UPDATES:
                if (!org.telegram.messenger.BuildConfig.NIMARKO_PLAY) ClientUpdates.open(owner);
                break;
            case ID_SOURCE_CODE:
                Browser.openUrl(owner.getContext(), SOURCE_REPOSITORY_URL);
                break;
            case ID_RESTART:
                if (owner.getParentActivity() == null) return;
                AlertDialog.Builder confirm = new AlertDialog.Builder(owner.getParentActivity());
                confirm.setTitle(LocaleController.getString(R.string.NM_HUB_Restart));
                confirm.setMessage(LocaleController.getString(R.string.NM_RestartRequired));
                confirm.setPositiveButton(LocaleController.getString(R.string.NM_Restart),
                        (d, w) -> AppRestartHelper.triggerRebirth(owner.getContext()));
                confirm.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
                owner.showDialog(confirm.create());
                break;
        }
    }

    static boolean channelAvailable() {
        return true;
    }

    private boolean projectChannel(TLRPC.Chat chat) {
        if (!ChatObject.isChannelAndNotMegaGroup(chat) || !chat.broadcast || chat.min
                || ChatObject.isKickedFromChat(chat)) return false;
        if (SettingsLinks.CHANNEL.equalsIgnoreCase(chat.username)) return true;
        if (chat.usernames != null) {
            for (TLRPC.TL_username name : chat.usernames) {
                if (name.active && SettingsLinks.CHANNEL.equalsIgnoreCase(name.username)) return true;
            }
        }
        return false;
    }

    private void openChannel() {
        if (!channelAvailable() || isPaused() || isFinished || !isLastFragment()
                || channelTimeout != null || !getUserConfig().isClientActivated()) return;
        Object local = getMessagesController().getUserOrChat(SettingsLinks.CHANNEL);
        if (local instanceof TLRPC.Chat chat && projectChannel(chat)) {
            getMessagesController().openChatOrProfileWith(null, chat, this, 1, false);
            return;
        }
        final long uid = getUserConfig().getClientUserId();
        final int login = getUserConfig().loginTime;
        final java.util.function.BooleanSupplier navigation = captureNavigationRequest();
        final java.util.function.BooleanSupplier valid = () -> channelAvailable() && !isPaused()
                && navigation.getAsBoolean() && isLastFragment() && getUserConfig().getClientUserId() == uid
                && getUserConfig().loginTime == login;
        final int generation = ++channelGeneration;
        TLRPC.TL_contacts_resolveUsername req = new TLRPC.TL_contacts_resolveUsername();
        req.username = SettingsLinks.CHANNEL;
        channelTimeout = () -> {
            if (generation != channelGeneration) return;
            cancelChannelRequest();
            if (valid.getAsBoolean()) showChannelError();
        };
        AndroidUtilities.runOnUIThread(channelTimeout, 10000);
        channelRequest = getConnectionsManager().sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (generation != channelGeneration) return;
            channelRequest = 0;
            cancelChannelRequest();
            if (!valid.getAsBoolean()) return;
            if (error == null && response instanceof TLRPC.TL_contacts_resolvedPeer found
                    && found.peer != null && found.peer.channel_id > 0) {
                for (TLRPC.Chat chat : found.chats) {
                    if (chat.id == found.peer.channel_id && projectChannel(chat)) {
                        getMessagesController().putChats(found.chats, false);
                        getMessagesController().openChatOrProfileWith(null, chat, this, 1, false);
                        return;
                    }
                }
            }
            showChannelError();
        }));
    }

    private void showChannelError() {
        BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(R.string.ErrorOccurred)).show();
    }

    private void cancelChannelRequest() {
        channelGeneration++;
        if (channelTimeout != null) AndroidUtilities.cancelRunOnUIThread(channelTimeout);
        if (channelRequest != 0) getConnectionsManager().cancelRequest(channelRequest, true);
        channelTimeout = null;
        channelRequest = 0;
    }

    private void openSearchEntry(SettingsSearchIndex.Entry entry) {
        if (entry == null || isFinished || !SettingsSearchIndex.isAvailable(entry, currentAccount)) {
            return;
        }
        switch (entry.screen) {
            case SettingsSearchIndex.ACTION_CHANNEL:
                openChannel();
                return;
            case SettingsSearchIndex.ACTION_UPDATES:
                openAction(this, ID_UPDATES);
                return;
            case SettingsSearchIndex.ACTION_SOURCE:
                openAction(this, ID_SOURCE_CODE);
                return;
            case SettingsSearchIndex.ACTION_RESTART:
                openAction(this, ID_RESTART);
                return;
        }
        BaseFragment fragment = fragmentFor(entry);
        if (fragment != null) presentFragment(fragment);
    }

    static BaseFragment fragmentFor(SettingsSearchIndex.Entry entry) {
        int screen = entry.screen;
        int itemId = entry.itemId;
        BaseFragment fragment = null;
        switch (screen) {
            case SettingsSearchIndex.SCREEN_ABOUT:
                fragment = new AboutPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_GENERAL:
                fragment = GeneralPreferencesActivity.forSetting(itemId);
                break;
            case SettingsSearchIndex.SCREEN_APPEARANCE:
                fragment = AppearancePreferencesActivity.forSetting(itemId);
                break;
            case SettingsSearchIndex.SCREEN_CHATS:
                fragment = ChatsPreferencesActivity.forSetting(itemId);
                break;
            case SettingsSearchIndex.SCREEN_ROUND_VIDEO:
                fragment = new org.telegram.ui.RoundVideoSettingsActivity();
                break;
            case SettingsSearchIndex.SCREEN_CAMERA:
                fragment = new CameraPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_PRIVACY:
                fragment = new PrivacyPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_PLUGINS:
                fragment = ClientPlugins.settings(false);
                break;
            case SettingsSearchIndex.SCREEN_PLUGIN_SETTINGS:
                fragment = ClientPlugins.settings(true);
                break;
            case SettingsSearchIndex.SCREEN_MEDIA:
                fragment = new MediaPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_BANNERS:
                fragment = new BannerPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_BYPASS:
                fragment = ClientRelays.settings(false);
                break;
            case SettingsSearchIndex.SCREEN_WHITELIST:
                fragment = ClientRelays.settings(true);
                break;
            case SettingsSearchIndex.SCREEN_TEXT_ANIMATION:
                fragment = new TextAnimPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_INFO_CARDS:
                fragment = new InfoCardsPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_ADVANCED:
                fragment = new DebugPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_FOLDERS:
                fragment = new FoldersPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_BOTTOM_TABS:
                fragment = new BottomTabsPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_MESSAGES_PROFILES:
                fragment = new MessagesAndProfilesPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_MESSAGE_MENU:
                fragment = new MessageMenuPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_MESSAGE_MENU_ITEMS:
                fragment = new MessageMenuItemsPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_MESSAGE_MENU_ORDER:
                fragment = new MessageMenuOrderPreferencesActivity();
                break;
            case SettingsSearchIndex.SCREEN_MESSAGE_FILTERS:
                fragment = new MessageFiltersPreferencesActivity().openAtSetting(entry.titleRes);
                break;
            case SettingsSearchIndex.SCREEN_RECENT:
                fragment = new RecentEmojisStickersPreferencesActivity();
                break;
            default:
                break;
        }
        if (fragment != null) {
            if (itemId != 0 && !entry.section) {
                if (fragment instanceof BasePreferencesActivity) {
                    ((BasePreferencesActivity) fragment).openAtSetting(itemId);
                } else if (fragment instanceof UniversalPreferencesActivity) {
                    ((UniversalPreferencesActivity) fragment).openAtSetting(itemId);
                } else if (fragment instanceof MessagesAndProfilesPreferencesActivity) {
                    ((MessagesAndProfilesPreferencesActivity) fragment).openAtSetting(itemId);
                }
            }
        }
        return fragment;
    }

    @Override
    public String getTitle() {
        return LocaleController.getString(R.string.Settings);
    }

    @Override
    public void onClick(UItem uItem, View view, int i, float f, float f2) {
        if (uItem.object instanceof SettingsSearchIndex.Entry entry) {
            openSearchEntry(entry);
            return;
        }
        switch (uItem.id) {
            case ID_ABOUT:
                presentFragment(new AboutPreferencesActivity());
                break;
            case ID_GENERAL:
                presentFragment(new GeneralPreferencesActivity());
                break;
            case ID_APPEARANCE:
                presentFragment(new AppearancePreferencesActivity());
                break;
            case ID_CHATS:
                presentFragment(new ChatsPreferencesActivity());
                break;
            case ID_CAMERA:
                presentFragment(new CameraPreferencesActivity());
                break;
            case ID_PRIVACY:
                presentFragment(new PrivacyPreferencesActivity());
                break;
            case ID_PLUGINS:
                if (ClientPlugins.supported()) presentFragment(ClientPlugins.settings(false));
                break;
            case ID_NIMARKO_MEDIA:
                presentFragment(new MediaPreferencesActivity());
                break;
            case ID_BANNERS:
                presentFragment(new BannerPreferencesActivity());
                break;
            case ID_WSBYPASS:
                if (!org.telegram.messenger.BuildConfig.NIMARKO_PLAY) presentFragment(ClientRelays.settings(false));
                break;
            case ID_PILLSTACK:
                presentFragment(new InfoCardsPreferencesActivity());
                break;
            case ID_TEXTANIM:
                presentFragment(new TextAnimPreferencesActivity());
                break;
            case ID_UPDATES:
            case ID_RESTART:
            case ID_SOURCE_CODE:
                openAction(this, uItem.id);
                break;
            case ID_DEBUG:
                presentFragment(new DebugPreferencesActivity());
                break;
            case ID_EXPERIMENTAL:
                presentFragment(new ExperimentalPreferencesActivity());
                break;
            default:
                break;
        }
    }
}
