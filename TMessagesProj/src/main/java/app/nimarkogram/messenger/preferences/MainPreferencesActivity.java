/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import org.telegram.tlgen.*;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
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
import java.util.HashSet;
import java.util.IdentityHashMap;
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
    private static final int ID_CHANGED_SWITCHES = 34;
    private SettingsHome home;
    private int channelRequest;
    private int channelGeneration;
    private Runnable channelTimeout;
    private SearchResultsList resultsList;
    private FrameLayout searchPanel;
    private static final int SEARCH_DELAY_MS = 80;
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
    private boolean changedSwitchesQuery;
    private long searchOwnerId;
    private SavedSearch pendingSearch;
    private boolean savedChangedOnly;
    private ActionBarMenuItem searchItem;
    private Runnable searchRefresh;
    private int displayedSourceTitle;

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
                changedSwitchesQuery = !query.isEmpty() && SettingsSearchIndex.normalizeForMatching(query)
                        .equals(SettingsSearchIndex.normalizeForMatching(
                                LocaleController.getString(R.string.NM_SettingsChangedSwitches)));
                refreshSearch();
            }
        });
        searchItem.setSearchFieldHint(LocaleController.getString(R.string.NM_SettingsSearchHint));
        searchItem.setContentDescription(LocaleController.getString(R.string.Search));
        createSearchPanel((FrameLayout) view);
        restoreSearch();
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
            return item instanceof SearchHeading other && id == other.id;
        }
    }

    private static final class SearchResultRow extends UItem {
        private final int position;

        SearchResultRow(SettingsSearchIndex.Entry entry, int position, CharSequence label, String description) {
            super(UItem.getFactory(SettingsActivity.SettingCell.Factory.class).viewType, false);
            this.position = position;
            id = entry.guid;
            object = entry;
            iconResId = entry.iconRes == 0 ? R.drawable.msg_settings_solar : entry.iconRes;
            IconBackgroundColors colors = searchColors(entry.screen);
            longValue = ((long) colors.bottom << 32) | (colors.top & 0xFFFFFFFFL);
            text = label;
            subtext = description;
        }

        @Override
        public boolean compare(AdapterWithDiffUtils.Item item) {
            return item instanceof SearchResultRow other && object == other.object
                    && Math.abs(position - other.position) <= 2;
        }
    }

    private void fillSearchItems(ArrayList<UItem> items) {
        if (displayedQuery.isEmpty()) {
            items.add(new SearchHeading(LocaleController.getString(R.string.NM_SettingsQuickAccess)).setId(ID_HEADER));
            items.add(SettingsActivity.SettingCell.Factory.of(ID_CHANGED_SWITCHES,
                    IconBackgroundColors.BLUE.top, IconBackgroundColors.BLUE.bottom,
                    R.drawable.msg_settings_solar, LocaleController.getString(R.string.NM_SettingsChangedSwitches), null));
            items.add(UItem.asShadow(null));
            fillCategories(items);
            return;
        }
        if (matches.isEmpty()) {
            items.add(UItem.asCenterShadow(LocaleController.getString(R.string.NM_SettingsSearchNoResults)));
            return;
        }

        items.add(new SearchHeading(LocaleController.getString(R.string.Search) + " · "
                + LocaleController.formatNumber(matches.size(), ' ')));
        String word = " " + displayedQuery;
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
            String label = entry.resultTitle(currentAccount).trim();
            String lower = label.toLowerCase();
            CharSequence title = lower.startsWith(displayedQuery) || lower.contains(word)
                    ? AndroidUtilities.generateSearchName(label, null, displayedQuery) : label;
            UItem row = new SearchResultRow(entry, items.size(), title, description);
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

    private static final class SearchAnimator extends DefaultItemAnimator {
        private static final int DURATION = 240;
        private static final int ARRIVAL_MS = 44;
        private static final int INTERRUPTED_ARRIVAL_MS = 80;
        private static final float OVERLAP_ALPHA = .1f;
        private final HashSet<RecyclerView.ViewHolder> fadingMoves = new HashSet<>();
        private final IdentityHashMap<View, UItem> previousItems = new IdentityHashMap<>();
        private final UniversalAdapter adapter;
        private boolean interrupted;
        private boolean replacingRows;

        SearchAnimator(UniversalAdapter adapter) {
            this.adapter = adapter;
            setSupportsChangeAnimations(false);
            setDelayAnimations(false);
            setAddDuration(150);
            setRemoveDuration(110);
            setMoveDuration(DURATION);
            setChangeDuration(0);
            setInterpolator(CubicBezierInterpolator.EASE_BOTH);
            setMoveInterpolator(CubicBezierInterpolator.DEFAULT);
        }

        boolean entering(RecyclerView.ViewHolder holder) {
            return mPendingAdditions.contains(holder) || isHolderAdding(holder);
        }

        boolean leaving(RecyclerView.ViewHolder holder) {
            return mPendingRemovals.contains(holder) || isHolderRemoving(holder);
        }

        void prepareUpdate(boolean hasRows) {
            interrupted = !mPendingAdditions.isEmpty();
            for (RecyclerView.ViewHolder holder : mAddAnimations) {
                if (holder.itemView.getAlpha() < .5f) {
                    interrupted = true;
                    break;
                }
            }
            replacingRows = interrupted && hasRows;
            setAddDuration(interrupted ? 110 : 150);
        }

        @Override
        public TimeInterpolator getAddInterpolator() {
            return interrupted ? CubicBezierInterpolator.EASE_OUT : super.getAddInterpolator();
        }

        private long rowDelay(View row) {
            int rank = Math.round(row.getY() / AndroidUtilities.dp(60));
            return 12L * Math.max(0, Math.min(5, rank));
        }

        private long interruptDelay(View row) {
            return row.getAlpha() == 1f ? rowDelay(row) : 0;
        }

        @Override
        public TimeInterpolator getRemoveInterpolator() {
            return mPendingMoves.isEmpty() ? super.getRemoveInterpolator() : CubicBezierInterpolator.EASE_OUT;
        }

        private boolean sameRow(View outgoing, View incoming, UItem item) {
            if (outgoing.getY() != incoming.getY() || outgoing.getHeight() != incoming.getHeight()) return false;
            UItem previous = previousItems.get(outgoing);
            return previous != null && previous.viewType == item.viewType
                    && previous.iconResId == item.iconResId && TextUtils.equals(previous.text, item.text)
                    && TextUtils.equals(previous.subtext, item.subtext);
        }

        @Override
        public void animateRemoveImpl(RecyclerView.ViewHolder holder, long delay) {
            if (!replacingRows) {
                if (!interrupted && mPendingMoves.isEmpty()) delay += rowDelay(holder.itemView);
                super.animateRemoveImpl(holder, delay);
                return;
            }
            long duration = getRemoveDuration();
            setRemoveDuration(Math.max(1, Math.round(duration * holder.itemView.getAlpha())));
            try {
                super.animateRemoveImpl(holder, delay + interruptDelay(holder.itemView));
            } finally {
                setRemoveDuration(duration);
            }
        }

        @Override
        public void animateAddImpl(RecyclerView.ViewHolder holder, long delay) {
            View view = holder.itemView;
            if (interrupted && !replacingRows) {
                super.animateAddImpl(holder, delay);
                return;
            }
            if (!interrupted && !mMoveAnimations.isEmpty()) {
                delay += ARRIVAL_MS;
            } else {
                long wait = 0;
                UItem item = interrupted ? adapter.getItem(holder.getAdapterPosition()) : null;
                for (RecyclerView.ViewHolder old : mRemoveAnimations) {
                    View row = old.itemView;
                    float alpha = row.getAlpha();
                    if (alpha <= OVERLAP_ALPHA) continue;
                    float overlap = Math.min(row.getY() + row.getHeight(), view.getBottom()) - Math.max(row.getY(), view.getTop());
                    if (overlap <= Math.min(row.getHeight(), view.getHeight()) * .25f) continue;
                    if (!interrupted) {
                        wait = ARRIVAL_MS + rowDelay(view);
                        break;
                    }
                    if (item != null && sameRow(row, view, item)) continue;
                    wait = Math.max(wait, interruptDelay(row) + Math.round((alpha - OVERLAP_ALPHA) * INTERRUPTED_ARRIVAL_MS));
                }
                delay += wait;
            }
            super.animateAddImpl(holder, delay);
        }

        @Override
        public boolean animateDisappearance(RecyclerView list, RecyclerView.ViewHolder holder,
                                            ItemHolderInfo before, ItemHolderInfo after) {
            View row = holder.itemView;
            float alpha = row.getAlpha();
            if (alpha == 0f) {
                endAnimation(holder);
                dispatchRemoveFinished(holder);
                return false;
            }
            float offset = row.getTranslationY();
            boolean queued = super.animateRemove(holder, before);
            if (queued) {
                row.setAlpha(alpha);
                row.setTranslationY(offset);
            }
            return queued;
        }

        @Override
        public void onRemoveFinished(RecyclerView.ViewHolder holder) {
            holder.itemView.setAlpha(1f);
            holder.itemView.setTranslationY(0f);
            super.onRemoveFinished(holder);
        }

        @Override
        public boolean animateAdd(RecyclerView.ViewHolder holder) {
            float alpha = leaving(holder) ? holder.itemView.getAlpha() : 0f;
            boolean queued = super.animateAdd(holder);
            if (queued) holder.itemView.setAlpha(alpha);
            return queued;
        }

        @Override
        public boolean animateMove(RecyclerView.ViewHolder holder, ItemHolderInfo info,
                                   int fromX, int fromY, int toX, int toY) {
            float alpha = holder.itemView.getAlpha();
            boolean queued = super.animateMove(holder, info, fromX, fromY, toX, toY);
            if (queued && alpha < 1f) {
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
        public boolean animateChange(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder,
                                     ItemHolderInfo info, int fromX, int fromY, int toX, int toY) {
            if (oldHolder == newHolder && fromX == toX && fromY == toY) {
                dispatchChangeFinished(oldHolder, true);
                return false;
            }
            return super.animateChange(oldHolder, newHolder, info, fromX, fromY, toX, toY);
        }
    }

    private final class SearchResultsList extends UniversalRecyclerView {
        private final SearchAnimator rowAnimator = new SearchAnimator(adapter);
        private final ArrayList<View> anchors = new ArrayList<>();
        private final AnimatedFloat backgroundAlpha = new AnimatedFloat(this, 160, CubicBezierInterpolator.EASE_BOTH);
        private final AnimatedFloat resize = new AnimatedFloat(1f, this, 0, SearchAnimator.DURATION, CubicBezierInterpolator.DEFAULT);
        private float startTop;
        private float cardTop;
        private float startBottom;
        private float cardBottom;
        private final AnimatedFloat gaps = new AnimatedFloat(this, SearchAnimator.DURATION, null);
        private final RectF card = new RectF();
        private final ArrayList<RectF> dividers = new ArrayList<>();
        private int dividerCount;
        private float visibleBottom = Float.MAX_VALUE;
        private int downTop;
        private float touchX, touchY;

        SearchResultsList() {
            super(MainPreferencesActivity.this, (items, adapter) -> fillSearchItems(items),
                    (item, view, position, x, y) -> {
                        if (resultsList != null && resultsList.canOpen(view)
                                && resultsList.getChildAdapterPosition(view) == position) {
                            MainPreferencesActivity.this.onClick(item, view, position, x, y);
                        }
                    }, (item, view, position, x, y) -> resultsList != null && resultsList.canOpen(view)
                            && resultsList.getChildAdapterPosition(view) == position
                            && SettingsLinks.share(MainPreferencesActivity.this, item, view));
            layoutManager = new LinearLayoutManager(getContext()) {
                @Override
                public boolean supportsPredictiveItemAnimations() {
                    return false;
                }
            };
            setLayoutManager(layoutManager);
            setItemAnimator(rowAnimator);
            setSections(true);
            setAccessibleItemClicks(true);
            setTranslateSelector(true);
            adapter.setApplyBackground(false);
            setClipToPadding(false);
        }

        private void finishResize() {
            resize.force(1f);
            gaps.force(displayedQuery.isEmpty());
            backgroundAlpha.force(displayedQuery.isEmpty() || !matches.isEmpty());
            visibleBottom = Float.MAX_VALUE;
        }

        private void beginResize(boolean hasRows) {
            for (int i = 0, count = layoutManager.getChildCount(); i < count; i++) {
                View row = layoutManager.getChildAt(i);
                rowAnimator.previousItems.put(row, adapter.getItem(getChildAdapterPosition(row)));
            }
            rowAnimator.prepareUpdate(hasRows);
            startTop = cardTop;
            startBottom = cardBottom;
            resize.force(0f);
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
            int limit = getHeight() + AndroidUtilities.dp(16);
            return canScrollVertically(1) ? limit : Math.min(bottom, limit);
        }

        @Override
        public void drawSectionsBackgrounds(Canvas canvas) {
            boolean quick = displayedQuery.isEmpty();
            boolean filled = quick || !matches.isEmpty();
            boolean animate = isAnimating() || resize.isInProgress() || gaps.isInProgress() || backgroundAlpha.isInProgress();
            float alpha = backgroundAlpha.set(filled, !animate);
            float split = CubicBezierInterpolator.EASE_BOTH.getInterpolation(Math.max(0f, 2f * gaps.set(quick, !animate) - 1f));
            float progress = resize.set(1f, !animate || startBottom <= 0f);
            int padding = AndroidUtilities.dp(12), radius = AndroidUtilities.dp(16);
            if (filled) {
                View heading = layoutManager.findViewByPosition(0);
                float edge = heading == null ? -radius : Math.max(-radius, heading.getTop());
                cardTop = AndroidUtilities.lerp(startTop, edge, progress);
                cardBottom = AndroidUtilities.lerp(startBottom, measureCardBottom(quick), progress);
            }
            visibleBottom = animate && filled ? cardBottom : Float.MAX_VALUE;
            if (!animate) {
                super.drawSectionsBackgrounds(canvas);
                return;
            }

            card.set(padding, cardTop, getWidth() - padding, cardBottom);
            float topRadius = radius;
            for (int i = 0; i < dividerCount && split > 0; i++) {
                RectF divider = dividers.get(i);
                if (divider.top >= cardBottom) break;
                if (divider.top <= card.top) continue;
                card.bottom = divider.top;
                drawSectionBackgroundRect(canvas, card, topRadius, radius * split, alpha);
                topRadius = radius * split;
                card.top = divider.top + divider.height() * split;
            }
            card.bottom = cardBottom;
            if (card.top < cardBottom) drawSectionBackgroundRect(canvas, card, topRadius, radius, alpha);
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            if (isAnimating()) {
                for (int i = 0, count = layoutManager.getChildCount(); i < count; i++) {
                    View row = layoutManager.getChildAt(i);
                    if (!rowAnimator.entering(getChildViewHolder(row))) anchors.add(row);
                }
            }
            int save = -1;
            if (visibleBottom < getHeight()) {
                save = canvas.save();
                canvas.clipRect(0, 0, getWidth(), visibleBottom);
            }
            super.dispatchDraw(canvas);
            if (save >= 0) canvas.restoreToCount(save);
            anchors.clear();
        }

        @Override
        public boolean drawChild(Canvas canvas, View child, long drawingTime) {
            if (child.getAlpha() == 0f) return false;
            if (anchors.isEmpty() || (child.getTranslationY() != 0f && !rowAnimator.leaving(getChildViewHolder(child)))) {
                return super.drawChild(canvas, child, drawingTime);
            }
            float rowTop = child.getY();
            float rowBottom = rowTop + child.getHeight();
            float top = rowTop;
            float bottom = rowBottom;
            for (int i = 0; i < anchors.size(); i++) {
                View anchor = anchors.get(i);
                if (anchor == child) continue;
                float y = anchor.getY();
                if (y < top) top = Math.max(top, y + anchor.getHeight());
                else bottom = Math.min(bottom, y);
            }
            if (top >= bottom) return false;
            if (top == rowTop && bottom == rowBottom) return super.drawChild(canvas, child, drawingTime);
            int save = canvas.save();
            canvas.clipRect(0, top, getWidth(), bottom);
            boolean drawn = super.drawChild(canvas, child, drawingTime);
            canvas.restoreToCount(save);
            return drawn;
        }

        @Override
        public View findChildViewUnder(float x, float y) {
            if (y >= visibleBottom) return null;
            View hit = null;
            for (int i = 0; i < layoutManager.getChildCount(); i++) {
                View row = layoutManager.getChildAt(i);
                if (x < row.getX() || x >= row.getX() + row.getWidth() || y < row.getY()
                        || y >= row.getY() + row.getHeight()) continue;
                if (row.getTranslationY() != 0f) return row;
                hit = row;
            }
            return hit;
        }

        private boolean canOpen(View view) {
            if (this != resultsList || !canUseResults() || !(view instanceof SettingsActivity.SettingCell)
                    || view.getParent() != this || !view.isEnabled() || view.getVisibility() != VISIBLE
                    || view.getAlpha() < .5f || getChildAdapterPosition(view) == RecyclerView.NO_POSITION) return false;
            return findChildViewUnder(view.getX() + view.getWidth() * .5f, view.getY() + view.getHeight() * .5f) == view;
        }

        private final AccessibilityDelegateCompat resultDelegate = new AccessibilityDelegateCompat() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfoCompat info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (canOpen(host)) {
                    info.setClickable(true);
                    info.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, android.os.Bundle arguments) {
                if (action == AccessibilityNodeInfoCompat.ACTION_CLICK) {
                    if (!canOpen(host)) return false;
                    cancelListPress(SearchResultsList.this);
                    clickItem(host, getChildAdapterPosition(host));
                    return true;
                }
                return super.performAccessibilityAction(host, action, arguments);
            }
        };

        @Override
        public void onChildAttachedToWindow(View child) {
            super.onChildAttachedToWindow(child);
            ViewCompat.setAccessibilityDelegate(child, resultDelegate);
        }

        @Override
        public void onChildDetachedFromWindow(View child) {
            rowAnimator.previousItems.remove(child);
            super.onChildDetachedFromWindow(child);
        }

        @Override
        protected boolean allowSelectChildAtPosition(View child) {
            return canOpen(child);
        }

        private void checkPressedRow(int top) {
            View pressed = getPressedChildView();
            if (pressed == null) return;
            float y = touchY - top;
            if (y < 0 || y >= getHeight() || findChildViewUnder(touchX, y) != pressed) {
                cancelClickRunnables(true);
            }
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            int top = this == resultsList && searchPanel != null ? searchPanel.getTop() : 0;
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                cancelListPress(this);
                if (event.getY() >= visibleBottom) return false;
                downTop = top;
            }
            touchX = event.getX();
            touchY = event.getY() + top;
            int delta = top - downTop;
            if (delta == 0) return super.dispatchTouchEvent(event);
            checkPressedRow(top);
            event.offsetLocation(0, delta);
            try {
                return super.dispatchTouchEvent(event);
            } finally {
                event.offsetLocation(0, -delta);
            }
        }
    }

    private void createSearchPanel(FrameLayout root) {
        Context context = root.getContext();
        searchPanel = new FrameLayout(context) {
            private int noticeTop;

            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                if (this == searchPanel && top != noticeTop && resultsList.canScrollVertically(-1)
                        && !resultsList.layoutManager.hasPendingScrollPosition()
                        && !resultsList.layoutManager.isSmoothScrolling()) {
                    resultsList.offsetChildrenVertical(noticeTop - top);
                }
                super.onLayout(changed, left, top, right, bottom);
                if (this == searchPanel && top != noticeTop) resultsList.checkPressedRow(top);
                noticeTop = top;
            }

            @Override
            public boolean onInterceptTouchEvent(MotionEvent event) {
                if (this != searchPanel || !canUseResults()) return true;
                return super.onInterceptTouchEvent(event);
            }

            @Override
            public boolean onTouchEvent(MotionEvent event) {
                return true;
            }
        };
        searchPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchPanel.setVisibility(View.INVISIBLE);
        searchPanel.setAlpha(0f);
        resultsList = new SearchResultsList();
        searchPanel.addView(resultsList, new FrameLayout.LayoutParams(-1, -1));
        root.addView(searchPanel, new FrameLayout.LayoutParams(-1, -1));
        androidx.core.view.ViewCompat.requestApplyInsets(root);
    }

    @Override
    public boolean canBeginSlide() {
        return !searching && searchPage.getFloatValue() == 0f && super.canBeginSlide();
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        return canBeginSlide() && super.isSwipeBackEnabled(event);
    }

    private boolean canUseResults() {
        return searching && !isPaused() && !isFinished && isLastFragment() && searchPage.getFloatValue() == 1f
                && searchRefresh == null && resultsList != null
                && !resultsList.hasPendingAdapterUpdates();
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
            bindSearchSession();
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
        if (list instanceof SearchResultsList results) results.finishResize();
    }

    private static void cancelListTouch(UniversalRecyclerView list) {
        list.stopScroll();
        cancelListPress(list);
    }

    private static void cancelListPress(UniversalRecyclerView list) {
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
            changedSwitchesQuery = false;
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
        if (searchQuery.isEmpty()) return Collections.emptyList();
        if (changedSwitchesQuery) {
            return ChangedSwitches.collect(currentAccount);
        }
        return SettingsSearchIndex.search(searchQuery, currentAccount);
    }

    private void showResults(List<SettingsSearchIndex.Entry> next, boolean animateRows, boolean resetPosition) {
        boolean replace = animateRows && resetPosition && resultsList.canScrollVertically(-1);
        if (animateRows) resultsList.beginResize(searchQuery.isEmpty() || !next.isEmpty());
        displayedQuery = searchQuery;
        displayedSourceTitle = searchQuery.isEmpty() ? 0 : SettingsSearchIndex.sourceTitleRes(currentAccount);
        matches = next;
        if (!animateRows) resultsList.finishResize();
        if (replace) resultsList.adapter.crossfadeToUpdatedItems();
        else resultsList.adapter.update(animateRows);
        if (resetPosition) resultsList.layoutManager.scrollToPositionWithOffset(0, 0);
    }

    private void refreshSearch() {
        refreshSearch(!searchQuery.isEmpty() && displayedQuery.equals(searchQuery)
                && displayedSourceTitle != SettingsSearchIndex.sourceTitleRes(currentAccount));
    }

    private void refreshSearch(boolean sourceChanged) {
        if (resultsList == null || !searching) return;
        if (sourceChanged) {
            List<SettingsSearchIndex.Entry> updated = findMatches();
            if (matches.equals(updated) && !SettingsSearchIndex.hasSourceResult(updated)) {
                displayedSourceTitle = SettingsSearchIndex.sourceTitleRes(currentAccount);
                return;
            }
        }
        if (!sourceChanged) cancelChannelRequest();
        cancelSearchRefresh();
        UniversalRecyclerView host = resultsList;
        cancelListTouch(host);
        if (!sourceChanged && displayedQuery.equals(searchQuery)) return;
        searchRefresh = new Runnable() {
            @Override
            public void run() {
                if (searchRefresh != this || resultsList != host || !searching || isPaused() || isFinished) return;
                if (host.isComputingLayout() || searchPage.getFloatValue() < 1f) {
                    host.postOnAnimation(this);
                    return;
                }
                searchRefresh = null;
                boolean animate = !sourceChanged && canAnimateSearch() && host.isLaidOut();
                if (!animate && host.isAnimating()) stopList(host);
                showResults(findMatches(), animate, !sourceChanged);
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
        changedSwitchesQuery = false;
        home = null;
    }

    private void restoreSearch() {
        SavedSearch saved = pendingSearch;
        pendingSearch = null;
        if (saved == null || !isSearchSessionCurrent()) return;
        changedSwitchesQuery = savedChangedOnly;
        searchText = savedChangedOnly ? LocaleController.getString(R.string.NM_SettingsChangedSwitches) : saved.text;
        searchQuery = SettingsSearchIndex.normalize(searchText);
        saved.restore(searchItem, resultsList, searchText);
    }

    @Override
    public void clearViews() {
        if (searchItem != null) {
            savedChangedOnly = changedSwitchesQuery;
            pendingSearch = searching && isSearchSessionCurrent()
                    ? new SavedSearch(searchItem.getSearchField(), displayedQuery.equals(searchQuery) ? resultsList : null,
                            searchPanel.getTop(), item -> item instanceof SearchResultRow ? -item.id : item.id)
                    : null;
        }
        releaseHome();
        super.clearViews();
    }

    private final NotificationCenter.NotificationCenterDelegate sourceObserver = (id, account, args) -> {
        if (account == currentAccount && searching && !isPaused() && !isFinished
                && !searchQuery.isEmpty() && searchRefresh == null
                && displayedSourceTitle != SettingsSearchIndex.sourceTitleRes(currentAccount)) {
            refreshSearch(true);
        }
    };

    @Override
    public boolean onFragmentCreate() {
        if (!super.onFragmentCreate()) return false;
        searchOwnerId = getUserConfig().getClientUserId();
        getNotificationCenter().addWeakObserver(sourceObserver, NotificationCenter.appConfigUpdated);
        getNotificationCenter().addWeakObserver(sourceObserver, NotificationCenter.currentUserPremiumStatusChanged);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        pendingSearch = null;
        getNotificationCenter().removeObserver(sourceObserver, NotificationCenter.appConfigUpdated);
        getNotificationCenter().removeObserver(sourceObserver, NotificationCenter.currentUserPremiumStatusChanged);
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
        if (searching && !isSearchSessionCurrent()) actionBar.closeSearchField(false);
        if (searching && resultsList != null) {
            if (changedSwitchesQuery) {
                String label = LocaleController.getString(R.string.NM_SettingsChangedSwitches);
                if (!searchQuery.equals(SettingsSearchIndex.normalize(label))) {
                    EditText input = searchItem.getSearchField();
                    input.setText(label);
                    input.selectAll();
                }
            }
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

    private boolean projectChannel(TLGen_Chat chat) {
        if (!ChatObject.isChannelAndNotMegaGroup(chat) || !chat.broadcast || chat.min
                || ChatObject.isKickedFromChat(chat)) return false;
        if (SettingsLinks.CHANNEL.equalsIgnoreCase(chat.username)) return true;
        if (chat.usernames != null) {
            for (TLGen_Username name : chat.usernames) {
                if (name.active && SettingsLinks.CHANNEL.equalsIgnoreCase(name.username)) return true;
            }
        }
        return false;
    }

    private void openChannel() {
        if (!channelAvailable() || isPaused() || isFinished || !isLastFragment()
                || channelTimeout != null || !getUserConfig().isClientActivated()) return;
        Object local = getMessagesController().getUserOrChat(SettingsLinks.CHANNEL);
        if (local instanceof TLGen_Chat chat && projectChannel(chat)) {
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
        TLMethod_contacts_resolveUsername req = new TLMethod_contacts_resolveUsername();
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
            if (error == null && response instanceof TLGen_contacts_ResolvedPeer found
                    && found.peer != null && found.peer.channel_id > 0) {
                for (TLGen_Chat chat : found.chats) {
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
        if (entry == null || isFinished || currentAccount != UserConfig.selectedAccount
                || searchOwnerId != getUserConfig().getClientUserId()) return;
        if (changedSwitchesQuery) {
            List<SettingsSearchIndex.Entry> current = ChangedSwitches.collect(currentAccount);
            if (!current.contains(entry)) {
                showResults(current, false, false);
                return;
            }
        } else if (!SettingsSearchIndex.isSearchable(entry, currentAccount)) {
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
            case ID_CHANGED_SWITCHES:
                if (canUseResults() && searchItem != null && displayedQuery.isEmpty() && searchQuery.isEmpty()) {
                    EditText input = searchItem.getSearchField();
                    input.setText(LocaleController.getString(R.string.NM_SettingsChangedSwitches));
                    input.selectAll();
                }
                break;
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
