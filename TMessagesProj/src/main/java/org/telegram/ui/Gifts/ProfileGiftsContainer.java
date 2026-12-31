/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Gifts;

import app.nimarkogram.messenger.utils.ui.ProfileListPadding;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.AndroidUtilities.ilerp;
import static org.telegram.messenger.AndroidUtilities.lerp;
import static org.telegram.messenger.LocaleController.formatPluralStringComma;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.messenger.Utilities.clamp01;
import static org.telegram.ui.Stars.StarGiftSheet.getGiftName;
import static org.telegram.ui.Stars.StarGiftSheet.isMineWithActions;

import android.app.Activity;
import android.content.Context;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.blur3.utils.Blur3Utils;
import org.telegram.utils.glass.GlassEngine;
import android.graphics.RectF;
import android.content.DialogInterface;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Pair;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.collection.LongSparseArray;
import androidx.core.math.MathUtils;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;


import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BirthdayController;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.FileLog;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.AlertDialogDecor;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.Theme;
import app.nimarkogram.messenger.utils.ui.SystemTextPaint;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.LoadingCell;
import org.telegram.ui.Components.AnimatedColor;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.ColoredImageSpan;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.EditTextCaption;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LinkSpanDrawable;
import org.telegram.ui.Components.RLottieDrawable;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.ScaleStateListAnimator;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.TextHelper;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;
import org.telegram.ui.Components.ViewPagerFixed;
import org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundColorProviderThemed;
import org.telegram.ui.Components.blur3.drawable.color.BlurredBackgroundProvider;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.PeerColorActivity;
import org.telegram.ui.ProfileActivity;
import org.telegram.ui.Stars.StarGiftSheet;
import org.telegram.ui.Stars.StarsController;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Objects;

import me.vkryl.android.animator.BoolAnimator;

public class ProfileGiftsContainer extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

    private final BaseFragment fragment;
    private final int currentAccount;
    private final long dialogId;
    private final StarsController.GiftsList list;
    public final StarsController.GiftsCollections collections;
    private final Theme.ResourcesProvider resourcesProvider;
    private int backgroundColor;

    private final HashMap<Integer, ScrollAnchor> scrollAnchors = new HashMap<>();
    private StarsController.GiftsList profilePreviewList;

    private static class ScrollAnchor {
        final int position, offset;
        final TLGen_SavedStarGift gift;

        ScrollAnchor(int position, int offset, TLGen_SavedStarGift gift) {
            this.position = position;
            this.offset = offset;
            this.gift = gift;
        }
    }

    private final ViewPagerFixed viewPager;
    private final ViewPagerFixed.TabsView tabsView;

    private final FrameLayout buttonContainer;
    private final CharSequence sendGiftsToFriendsText, addGiftsText;
    private final ButtonWithCounterView button;
    private ProfileActivity.Button2 button2;

    public void setButtonGlass(BlurredBackgroundDrawableViewFactory factory, BlurredBackgroundProvider colors) {
        if (button2 == null) {
            return;
        }
        final BlurredBackgroundDrawable drawable = factory.create(button2, colors != null ? colors
                : new BlurredBackgroundColorProviderThemed(resourcesProvider, Theme.key_windowBackgroundWhite));
        drawable.setPadding(dp(8));
        drawable.setRadius(dp(22));
        button2.setBackground(drawable);
    }
    private int buttonContainerHeightDp;

    private final LinearLayout checkboxLayout;
    private final TextView checkboxTextView;
    private final CheckBox2 checkbox;
    private final FrameLayout bulletinContainer;

    private int checkboxRequestId = -1;

    public ItemOptions currentMenu;

    protected int processColor(int color) {
        return color;
    }

    private CharSequence addCollectionTabText;
    private void fillTabs(boolean animated) {
        if (viewPager == null || tabsView == null) return;
        final Page current = getCurrentPage();
        final Page incoming = (Page) viewPager.getViewPages()[1];
        final int currentIndex = indexOfPage(current);
        final int nextIndex = indexOfPage(incoming);
        if (current != null && (!pageMatches(current, currentIndex, viewPager.getCurrentPosition()) ||
                incoming != null && !pageMatches(incoming, nextIndex, viewPager.getNextPosition()))) {
            final boolean selectingIncoming = incoming != null && (tabsView.isAnimatingIndicator() ||
                    viewPager.getSelectionForRebind() == viewPager.getNextPosition());
            int position = selectingIncoming && nextIndex >= 0 ? nextIndex : Math.max(0, currentIndex);
            if (currentIndex < 0 && current.reordering) {
                current.reorderSnapshot = null;
                current.setReordering(false);
            }
            viewPager.rebindCurrentPage(position);
        } else {
            viewPager.fillTabs(animated);
        }
        scrollAnchors.keySet().removeIf(id -> id != 0 && visibleCollectionIndex(id) < 0);
        checkScrollToCollection();
    }

    private int visibleCollectionIndex(int id) {
        final ArrayList<TLGen_StarGiftCollection> visible = collections.getCollections();
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i).collection_id == id) return i;
        }
        return -1;
    }

    private int indexOfPage(Page page) {
        if (page == null || page.list == null) return -1;
        if (!page.isCollection) return 0;
        int index = visibleCollectionIndex(page.list.collectionId);
        return index < 0 ? -1 : 1 + index;
    }

    private boolean pageMatches(Page page, int visibleIndex, int pagerIndex) {
        return visibleIndex >= 0 && visibleIndex == pagerIndex &&
            page.list == (visibleIndex == 0 ? list : collections.getListByIndex(visibleIndex - 1));
    }

    private int externalPaddingTop;

    private int overscanTop, overscanBottom;
    public void setPaddingTop(int paddingTop) {
        if (externalPaddingTop != paddingTop) {
            externalPaddingTop = paddingTop;

            updatePagesPadding();

            updateTabsY();
            updateButton();
        }
    }

    public void setOverscan(int top, int bottom) {
        if (overscanTop != top || overscanBottom != bottom) {
            overscanTop = top;
            overscanBottom = bottom;
            setClipChildren(top == 0 && bottom == 0);
            viewPager.setClipChildren(top == 0 && bottom == 0);
            updatePagesPadding();
        }
    }

    private void updatePagesPadding() {
        for (View view : viewPager.getViewPages()) {
            if (view instanceof Page) {
                final Page page = (Page) view;
                page.updatePadding();
            }
        }
    }

    private @Nullable GlassEngine glassEngine;

    public void setGlassEngine(GlassEngine engine) {
        glassEngine = engine;
        engine.addScrolledView(viewPager);
        for (View view : viewPager.getViewPages()) {
            if (view instanceof Page) {
                engine.addScrolledView(((Page) view).listView);
            }
        }
    }

    public void capturePages(Canvas canvas, RectF position, ViewGroup root) {
        if (!isShown() || getAlpha() <= 0 || viewPager.getAlpha() <= 0) return;
        for (View view : viewPager.getViewPages()) {
            if (view instanceof Page && view.getVisibility() == VISIBLE && view.getAlpha() > 0) {
                final RecyclerListView listView = ((Page) view).listView;
                if (listView.getVisibility() != VISIBLE || listView.getAlpha() <= 0) continue;
                float alpha = getAlpha() * viewPager.getAlpha() * view.getAlpha() * listView.getAlpha();
                View ancestor = getParent() instanceof View ? (View) getParent() : null;
                while (ancestor != null && ancestor != root) {
                    alpha *= ancestor.getAlpha();
                    ancestor = ancestor.getParent() instanceof View ? (View) ancestor.getParent() : null;
                }
                Blur3Utils.captureRelativeParent(listView, canvas, position, listView, root,
                        Math.round(255 * Utilities.clamp01(alpha)));
            }
        }
    }

    public static class Page extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {

        private ProfileListPadding profilePadding;
        private final ProfileGiftsContainer parent;
        private final int currentAccount;
        private final Theme.ResourcesProvider resourcesProvider;

        public boolean isCollection;
        @Nullable
        public StarsController.GiftsList list;

        private final UniversalRecyclerView listView;
        private final ItemTouchHelper reorder;

        private static final int RETRY_GIFTS = -1001;
        private LoadingCell initialLoadingView;
        private boolean reordering;
        private StarsController.GiftsList pressedList;
        private TLGen_SavedStarGift pressedGift;

        private boolean restoreScroll = true;
        private boolean previewFromTop;

        private boolean isPreviewingTop() {
            return previewFromTop || list != null && list == parent.profilePreviewList;
        }

        private boolean canAlignWithTabs() {
            return hasTabs && !reordering && !parent.reorderingCollections && isInTouchMode()
                    && listView.getScrollState() != RecyclerView.SCROLL_STATE_DRAGGING
                    && listView.getFocusedChild() == null && !AndroidUtilities.isAccessibilityScreenReaderEnabled();
        }

        private boolean shouldStartAtTop() {
            return (isPreviewingTop() || parent.isProfileExpanded() && parent.getCurrentPage() == this)
                    && isShown() && canAlignWithTabs();
        }

        private void alignWithTabs() {
            if (list == null || !shouldStartAtTop() || listView.isComputingLayout()) return;
            final LinearLayoutManager layout = listView.layoutManager;
            if (listView.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING) listView.stopScroll();
            if (listView.canScrollVertically(-1) || layout.hasPendingScrollPosition() && !layout.hasPendingScrollPosition(0, 0)) {
                if (!isPreviewingTop()) parent.scrollAnchors.remove(list.collectionId);
                restoreScroll = true;
                layout.scrollToPositionWithOffset(0, 0);
            }
        }

        private final Runnable alignAfterScroll = this::alignWithTabs;

        private void updateRefreshDepth() {
            if (list == null || restoreScroll || isPreviewingTop()) return;
            if (!listView.canScrollVertically(-1)) {
                list.setRefreshDepth(0);
                return;
            }
            int last = listView.layoutManager.findLastVisibleItemPosition();
            if (last >= 0) list.setRefreshDepth(last + 3);
        }

        private void rememberScroll() {
            if (list == null || restoreScroll || isPreviewingTop()) return;
            final int position = listView.layoutManager.findFirstVisibleItemPosition();
            final View row = listView.layoutManager.findViewByPosition(position);
            if (row == null || !listView.canScrollVertically(-1)) {
                parent.scrollAnchors.remove(list.collectionId);
                return;
            }
            final int offset = listView.layoutManager.getDecoratedTop(row) - listView.getPaddingTop();
            final ScrollAnchor previous = parent.scrollAnchors.get(list.collectionId);
            if (previous != null && previous.gift != null) {
                for (int i = position; i < position + listView.getSpanCount(); i++) {
                    View child = listView.layoutManager.findViewByPosition(i);
                    if (child == null || listView.layoutManager.getDecoratedTop(child) != listView.layoutManager.getDecoratedTop(row)) break;
                    if (child instanceof GiftSheet.GiftCell cell && StarsController.eq(previous.gift, cell.getSavedGift())) {
                        parent.scrollAnchors.put(list.collectionId, new ScrollAnchor(i, offset, cell.getSavedGift()));
                        return;
                    }
                }
            }
            final TLGen_SavedStarGift gift = row instanceof GiftSheet.GiftCell ? ((GiftSheet.GiftCell) row).getSavedGift() : null;
            parent.scrollAnchors.put(list.collectionId, new ScrollAnchor(position, offset, gift));
        }

        private void applyScroll() {
            if (list == null) return;
            if (list.gifts.isEmpty()) parent.scrollAnchors.remove(list.collectionId);
            final ScrollAnchor anchor = isPreviewingTop() || shouldStartAtTop() ? null : parent.scrollAnchors.get(list.collectionId);
            int position = 0;
            if (anchor != null) {
                position = Math.min(anchor.position, Math.max(0, listView.adapter.getItemCount() - 1));
                if (anchor.gift != null) {
                    position = Math.min(position, list.gifts.size());
                    if (position == 0 || !StarsController.eq(anchor.gift, list.gifts.get(position - 1))) {
                        for (int i = 0; i < list.gifts.size(); i++) {
                            if (StarsController.eq(anchor.gift, list.gifts.get(i))) {
                                position = 1 + i;
                                break;
                            }
                        }
                    }
                }
            }
            if (restoreScroll || anchor == null || position != anchor.position) {
                restoreScroll = true;
                listView.layoutManager.scrollToPositionWithOffset(position, anchor == null ? 0 : anchor.offset);
            }
        }

        private boolean updatePosted;
        private boolean pendingUpdateAnimated;
        public void update(boolean animated) {
            if (listView == null || listView.adapter == null) return;
            if (updatePosted) {
                animated &= pendingUpdateAnimated;
            }
            if (listView.isComputingLayout()) {
                pendingUpdateAnimated = animated;
                if (!updatePosted) {
                    updatePosted = true;
                    listView.postOnAnimation(updateAfterLayout);
                }
                return;
            }
            if (updatePosted) {
                updatePosted = false;
                listView.removeCallbacks(updateAfterLayout);
            }
            rememberScroll();
            if (!animated && listView.getItemAnimator() != null) {
                listView.getItemAnimator().endAnimations();
            }
            listView.setSpanCount(gridColumns(list == null ? 0 : expectedGiftCount()));
            listView.adapter.update(animated);
            applyScroll();
        }

        private final Runnable updateAfterLayout = () -> update(pendingUpdateAnimated);
        public Page(ProfileGiftsContainer parent, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
            super(parent.getContext());

            final Context context = parent.getContext();
            this.parent = parent;
            this.currentAccount = currentAccount;
            this.resourcesProvider = resourcesProvider;

            listView = new UniversalRecyclerView(context, currentAccount, 0, false, this::fillItems, null, null, resourcesProvider, 3, LinearLayoutManager.VERTICAL) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent event) {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        pressedList = list;
                        pressedGift = liveGift(findChildViewUnder(event.getX(), event.getY()));
                    }
                    boolean handled = super.dispatchTouchEvent(event);
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        pressedList = null;
                        pressedGift = null;
                    }
                    return handled;
                }

                @Override
                public void onChildAttachedToWindow(View child) {
                    super.onChildAttachedToWindow(child);
                    if (child instanceof GiftSheet.GiftCell) {
                        child.setAccessibilityDelegate(giftAccessibility);
                    }
                }

                @Override
                protected void onLayout(boolean changed, int l, int t, int r, int b) {
                    if (shouldStartAtTop() && adapter.getItemCount() > 0) {
                        layoutManager.setPendingScrollPositionNoLayout(0, 0, false);
                    }
                    super.onLayout(changed, l, t, r, b);
                    restoreScroll = false;
                    alignWithTabs();
                    updateRefreshDepth();
                    parent.updateTabsY();
                }
            };
            listView.setInstantClick(true);
            listView.setOnItemClickListener((view, position, x, y) -> {
                UItem item = listView.adapter.getItem(position);
                if (item != null && item.id == RETRY_GIFTS && list != null && list.hasLoadError()
                        && listView.getChildAdapterPosition(view) == position) {
                    list.retryLoad();
                } else {
                    dispatchGiftAction(view, false, true);
                }
            });
            listView.setOnItemLongClickListener((view, position, x, y) -> dispatchGiftAction(view, true, true));
            profilePadding = new ProfileListPadding(listView);
            listView.adapter.setApplyBackground(false);
            listView.setSelectorType(9);
            listView.setSelectorDrawableColor(0);
            listView.setClipToPadding(false);
            listView.setClipChildren(false);
            addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
            updatePadding();
            listView.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                    if (dy != 0 && shouldStartAtTop()) {
                        listView.removeCallbacks(alignAfterScroll);
                        listView.postOnAnimation(alignAfterScroll);
                    } else if (dy != 0) {
                        updateRefreshDepth();
                    }
                    if (list != null && isAttachedToWindow() && (!listView.canScrollVertically(1) || isLoadingVisible())) {
                        list.load();
                    }
                    parent.updateTabsY();
                }
            });
            DefaultItemAnimator itemAnimator = new DefaultItemAnimator() {
                @Override
                protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                    super.onMoveAnimationUpdate(holder);
                    parent.updateTabsY();
                }
                @Override
                protected void onAddAnimationUpdate(RecyclerView.ViewHolder holder) {
                    super.onAddAnimationUpdate(holder);
                    parent.updateTabsY();
                }
                @Override
                protected void onChangeAnimationUpdate(RecyclerView.ViewHolder holder) {
                    super.onChangeAnimationUpdate(holder);
                    parent.updateTabsY();
                }
                @Override
                protected void onRemoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                    super.onRemoveAnimationUpdate(holder);
                    parent.updateTabsY();
                }
            };
            itemAnimator.setSupportsChangeAnimations(false);
            itemAnimator.setDelayAnimations(false);
            itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            itemAnimator.setDurations(350);
            listView.setItemAnimator(itemAnimator);

            reorder = new ItemTouchHelper(new ItemTouchHelper.Callback() {
                private boolean canReorder(TLGen_SavedStarGift gift) {
                    return reordering && gift != null && (isCollection || gift.pinned_to_top && !gift.unsaved);
                }

                @Override
                public boolean isLongPressDragEnabled() {
                    return reordering;
                }

                @Override
                public boolean isItemViewSwipeEnabled() {
                    return reordering;
                }

                @Override
                public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                    final TLGen_SavedStarGift savedStarGift = liveGift(viewHolder.itemView);
                    if (canReorder(savedStarGift) && isPressedGift(savedStarGift)) {
                        return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN | ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT, 0);
                    }
                    return makeMovementFlags(0, 0);
                }

                @Override
                public boolean canDropOver(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder current, @NonNull RecyclerView.ViewHolder target) {
                    return canReorder(liveGift(target.itemView));
                }

                @Override
                public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                    if (list == null || !reordering) {
                        return false;
                    }
                    final int fromGiftIndex = liveGiftIndex(viewHolder.itemView);
                    final int toGiftIndex = liveGiftIndex(target.itemView);
                    if (fromGiftIndex < 0 || toGiftIndex < 0 || fromGiftIndex == toGiftIndex) return false;
                    final TLGen_SavedStarGift fromGift = list.gifts.get(fromGiftIndex);
                    if (!isPressedGift(fromGift) || !canReorder(fromGift) || !canReorder(list.gifts.get(toGiftIndex))) return false;
                    final int fromPosition = viewHolder.getAdapterPosition();
                    final int toPosition = target.getAdapterPosition();
                    if (isCollection) {
                        list.reorder(fromGiftIndex, toGiftIndex);
                        parent.collections.updateIcon(list.collectionId);
                    } else {
                        list.reorderPinned(fromGiftIndex, toGiftIndex);
                    }
                    listView.adapter.notifyItemMoved(fromPosition, toPosition);
                    listView.adapter.updateWithoutNotify();
                    if (isCollection) {
                        parent.fillTabs(true);
                    }
                    if (parent.fragment instanceof ProfileActivity && ((ProfileActivity) parent.fragment).giftsView != null) {
                        ((ProfileActivity) parent.fragment).giftsView.update();
                    }
                    return true;
                }

                @Override
                public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {

                }

                @Override
                public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                    if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) {
                    } else {
                        if (listView != null) {
                            listView.cancelClickRunnables(false);
                        }
                        if (viewHolder != null) {
                            viewHolder.itemView.setPressed(true);
                        }
                    }
                    super.onSelectedChanged(viewHolder, actionState);
                }

                @Override
                public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                    super.clearView(recyclerView, viewHolder);
                    viewHolder.itemView.setPressed(false);
                }
            });
            reorder.attachToRecyclerView(listView);
        }

        public void bind(boolean isCollection, StarsController.GiftsList list) {
            if (this.list != list) {
                rememberScroll();
                listView.removeCallbacks(alignAfterScroll);
                restoreScroll = true;
                listView.stopScroll();
            }
            this.isCollection = isCollection;
            this.list = list;
            previewFromTop = parent.viewPager.getViewPages()[1] == this && (parent.isProfileExpanded()
                    || parent.getTabsVisibility() > 0f && (parent.viewPager.isPageTransitionRunning()
                    || parent.tabsView.isAnimatingIndicator() && list != null && !parent.scrollAnchors.containsKey(list.collectionId)));
            updatePadding();
            hasTabs = !parent.collections.getCollections().isEmpty() || parent.canAdd();
            if (parent.list == list ? emptyView1 == null : emptyView2 == null) {
                updateEmptyView();
            }
            listView.animate().cancel();
            listView.setAlpha(1f);
            if (list != null) {
                list.load();
            }
            update(false);
            if (emptyView2Layout != null) {
                emptyView2Layout.setVisibility(parent.collections.isMine() ? View.VISIBLE : View.GONE);
            }
        }

        private int visibleHeight = AndroidUtilities.displaySize.y;
        public void setVisibleHeight(int height) {
            this.visibleHeight = height;
            final float alpha = clamp01(ilerp((float) visibleHeight, dp(150), dp(220)));
            final float scale = lerp(0.6f, 1.0f, alpha);
            if (emptyView1Layout != null) {
                emptyView1Layout.setAlpha(alpha);
                emptyView1Layout.setScaleX(scale);
                emptyView1Layout.setScaleY(scale);
            }
            if (emptyView1 != null) {
                emptyView1.setTranslationY(-(getMeasuredHeight() - visibleHeight) / 2.0f);
            }
            if (emptyView2Layout != null) {
                emptyView2Layout.setAlpha(alpha);
                emptyView2Layout.setScaleX(scale);
                emptyView2Layout.setScaleY(scale);
            }
            if (emptyView2 != null) {
                emptyView2.setTranslationY(-(getMeasuredHeight() - visibleHeight) / 2.0f);
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            setVisibleHeight(visibleHeight);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.starUserGiftsLoaded);
        }

        @Override
        protected void onDetachedFromWindow() {
            rememberScroll();
            previewFromTop = false;
            restoreScroll = true;
            pressedGift = null;
            pressedList = null;
            super.onDetachedFromWindow();
            NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.starUserGiftsLoaded);
            listView.removeCallbacks(updateAfterLayout);
            listView.removeCallbacks(alignAfterScroll);
            updatePosted = false;
            listView.animate().cancel();
            listView.setAlpha(1f);
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (id == NotificationCenter.starUserGiftsLoaded) {
                if (args[1] != list)
                    return;

                update(true);
                if (list != null && isAttachedToWindow() && (!listView.canScrollVertically(1) || isLoadingVisible())) {
                    list.load();
                }
            }
        }

        private FrameLayout emptyView1;
        private LinearLayout emptyView1Layout;
        private TextView emptyView1Title;
        private TextView emptyView1Button;

        private FrameLayout emptyView2;
        private LinearLayout emptyView2Layout;
        private TextView emptyView2Title;
        private TextView emptyView2Subtitle;
        private ButtonWithCounterView emptyView2Button;
        private void updateEmptyView() {
            if (emptyView1 != null) {
                removeView(emptyView1);
            }
            if (emptyView2 != null) {
                removeView(emptyView2);
            }
            if (parent.list == list) {
                emptyView2 = null;
                emptyView2Title = null;
                emptyView2Subtitle = null;
                emptyView2Button = null;
                emptyView2Layout = null;

                emptyView1 = new FrameLayout(getContext());

                emptyView1Layout = new LinearLayout(getContext());
                emptyView1Layout.setOrientation(LinearLayout.VERTICAL);
                emptyView1.addView(emptyView1Layout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

                BackupImageView emptyView1Image = new BackupImageView(getContext());
                emptyView1Image.setImageDrawable(new RLottieDrawable(R.raw.utyan_empty, dp(120), dp(120)));
                emptyView1Layout.addView(emptyView1Image, LayoutHelper.createLinear(120, 120, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 0));

                emptyView1Title = new TextView(getContext());
                emptyView1Title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
                emptyView1Title.setTypeface(AndroidUtilities.bold());
                ThemeBind.textColor(emptyView1Title, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
                emptyView1Title.setText(LocaleController.getString(R.string.ProfileGiftsNotFoundTitle));
                emptyView1Layout.addView(emptyView1Title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 12, 0, 0));

                emptyView1Button = new TextView(getContext());
                emptyView1Button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                ThemeBind.textColor(emptyView1Button, Theme.key_featuredStickers_addButton, resourcesProvider);
                emptyView1Button.setText(LocaleController.getString(R.string.ProfileGiftsNotFoundButton));
                emptyView1Button.setOnClickListener(v -> {
                    if (list != null) {
                        list.resetFilters();
                    }
                });
                emptyView1Button.setPadding(dp(10), dp(4), dp(10), dp(4));
                ThemeBind.selectorBackground(emptyView1Button, Theme.createRadSelectorDrawable(Theme.multAlpha(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider), .10f), 4, 4), null, ThemeBind.multAlpha(Theme.key_featuredStickers_addButton, .10f), resourcesProvider);
                ScaleStateListAnimator.apply(emptyView1Button);
                emptyView1Layout.addView(emptyView1Button, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 8, 0, 0));

                addView(emptyView1, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));
                listView.setEmptyView(emptyView1);
            } else {
                emptyView1 = null;
                emptyView1Title = null;
                emptyView1Button = null;
                emptyView1Layout = null;

                emptyView2 = new FrameLayout(getContext());

                emptyView2Layout = new LinearLayout(getContext());
                emptyView2Layout.setOrientation(LinearLayout.VERTICAL);
                emptyView2.addView(emptyView2Layout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

                emptyView2Title = new TextView(getContext());
                emptyView2Title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
                emptyView2Title.setTypeface(AndroidUtilities.bold());
                ThemeBind.textColor(emptyView2Title, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
                emptyView2Title.setText(getString(R.string.Gift2CollectionEmptyTitle));
                emptyView2Layout.addView(emptyView2Title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 0, 0, 0));

                emptyView2Subtitle = new TextView(getContext());
                emptyView2Subtitle.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
                ThemeBind.textColor(emptyView2Subtitle, Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
                emptyView2Subtitle.setText(getString(R.string.Gift2CollectionEmptyText));
                emptyView2Layout.addView(emptyView2Subtitle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL, 0, 10, 0, 0));

                emptyView2Button = new ButtonWithCounterView(getContext(), resourcesProvider);
                emptyView2Button.setText(getString(R.string.Gift2CollectionEmptyButton), false);
                emptyView2Layout.addView(emptyView2Button, LayoutHelper.createLinear(200, 44, Gravity.CENTER_HORIZONTAL, 0, 19, 0, 12));
                emptyView2Button.setOnClickListener(v -> {
                    parent.addGifts();
                });

                addView(emptyView2, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL, 0, -12, 0, 0));
                listView.setEmptyView(emptyView2);

                if (emptyView2Layout != null) {
                    emptyView2Layout.setVisibility(parent.collections.isMine() ? View.VISIBLE : View.GONE);
                }
            }
        }

        private boolean isLoadingVisible() {
            for (int i = 0; i < listView.getChildCount(); ++i) {
                if (listView.getChildAt(i) instanceof FlickerLoadingView)
                    return true;
            }
            return false;
        }

        private ArrayList<TLGen_SavedStarGift> reorderSnapshot;

        private void setReordering(boolean reordering) {
            if (this.reordering == reordering) return;
            this.reordering = reordering;
            if (reordering) {
                reorderSnapshot = list != null ? list.getOrderSnapshot() : null;
            }
            parent.updatedReordering(parent.isReordering());
            for (int i = 0; i < listView.getChildCount(); ++i) {
                final View child = listView.getChildAt(i);
                if (child instanceof GiftSheet.GiftCell) {
                    ((GiftSheet.GiftCell) child).setReordering(reordering, true);
                }
            }
            if (listView.adapter != null) {
                listView.adapter.updateWithoutNotify();
            }
        }

        public void resetReordering() {
            if (!reordering) return;
            if (list != null) {
                list.sendReorder(reorderSnapshot);
            }
            reorderSnapshot = null;
            setReordering(false);
        }

        public boolean hasReorderChanges() {
            return reordering && list != null && list.isOrderChanged(reorderSnapshot);
        }

        public void discardReordering() {
            if (!reordering) return;
            if (list != null && list.isOrderChanged(reorderSnapshot)) {
                list.restoreOrder(reorderSnapshot);
                if (isCollection) {
                    parent.collections.updateIcon(list.collectionId);
                    parent.fillTabs(true);
                }
                if (parent.fragment instanceof ProfileActivity && ((ProfileActivity) parent.fragment).giftsView != null) {
                    ((ProfileActivity) parent.fragment).giftsView.update();
                }
                if (listView.adapter != null) {
                    listView.adapter.update(true);
                }
            }
            reorderSnapshot = null;
            setReordering(false);
        }

        private boolean hasTabs;
        public void setHasTabs(boolean hasTabs) {
            if (this.hasTabs == hasTabs) return;
            this.hasTabs = hasTabs;
            update(true);
            parent.updateTabsY();
        }

        private void updatePadding() {
            setClipChildren(parent.overscanTop == 0);
            final MarginLayoutParams lp = (MarginLayoutParams) listView.getLayoutParams();
            if (lp.topMargin != -parent.overscanTop || lp.bottomMargin != -parent.overscanBottom) {
                lp.topMargin = -parent.overscanTop;
                lp.bottomMargin = -parent.overscanBottom;
                listView.setLayoutParams(lp);
            }
            profilePadding.apply(dp(9), parent.overscanTop + parent.externalPaddingTop, dp(9), parent.overscanBottom + dp(30 + 56));
        }
        public float getTabsHeight() {
            if (hasTabs && (isPreviewingTop() || !listView.canScrollVertically(-1) || shouldStartAtTop())) {
                return parent.externalPaddingTop + dp(42);
            }
            final float listTop = listView.getY();
            for (int i = 0; i < listView.getChildCount(); ++i) {
                final View child = listView.getChildAt(i);
                final int position = listView.getChildAdapterPosition(child);
                if (child instanceof GiftSheet.GiftCell) {
                    if (position == 0) {
                        return Math.max(0, listTop + child.getY());
                    }
                } else {
                    if (position == 0) {
                        return Math.max(0, listTop + child.getY() + child.getHeight() * child.getAlpha());
                    }
                }
            }
            return 0;
        }

        public boolean isReordering() {
            return reordering;
        }

        private int expectedGiftCount() {
            final int loaded = list.gifts.size();
            if (list.endReached) return loaded;
            if ((loaded > 0 || list.lastOffset != null) && list.totalCount > 0) {
                return Math.max(loaded, list.totalCount);
            }
            if (list.hasFilters()) return 0;
            int hint = 0;
            if (isCollection) {
                final TLGen_StarGiftCollection collection = parent.collections.findById(list.collectionId);
                if (collection != null) hint = collection.gifts_count;
            } else if (parent.fragment instanceof ProfileActivity profile) {
                if (parent.dialogId > 0) {
                    final TLGen_UserFull user = profile.getUserInfo();
                    if (user != null && user.id == parent.dialogId) hint = user.stargifts_count;
                } else {
                    final TLGen_ChatFull chat = profile.getChatInfo();
                    if (chat != null && chat.id == -parent.dialogId) hint = chat.stargifts_count;
                }
            }
            return hint >= loaded ? hint : 0;
        }

        private static int gridColumns(int expected) {
            return expected > 0 ? Math.min(3, expected) : 3;
        }

        private static class LoadingGiftFactory extends UItem.UItemFactory<FlickerLoadingView> {
            static { setup(new LoadingGiftFactory()); }

            static UItem at(int slot, int columns) {
                final UItem item = UItem.ofFactory(LoadingGiftFactory.class).setId(slot).setSpanCount(1);
                item.intValue = columns;
                return item;
            }

            @Override
            public FlickerLoadingView createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
                FlickerLoadingView view = new FlickerLoadingView(context, resourcesProvider) {
                    @Override
                    protected void onMeasure(int widthSpec, int heightSpec) {
                        setMeasuredDimension(MeasureSpec.getSize(widthSpec), resolveSize(GiftSheet.GiftCell.getProfileRowMinHeight(), heightSpec));
                    }
                };
                view.setIsSingleCell(true);
                view.setViewType(FlickerLoadingView.STAR_GIFT);
                return view;
            }

            @Override
            public boolean isClickable() {
                return false;
            }
        }

        public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
            if (list == null)
                return;
            if (!list.hasLoadError() && list.hasFilters() && list.gifts.size() <= 0 && list.endReached && !list.loading)
                return;
            final int loaded = list.gifts.size();
            final int expected = expectedGiftCount();
            final int columns = gridColumns(expected);
            for (int i = 0; i < loaded; i++) {
                TLGen_SavedStarGift userGift = list.gifts.get(i);
                items.add(GiftSheet.GiftCell.Factory.asProfileGift(list, i, isCollection)
                    .setId(columns)
                    .setReordering(reordering && (list != parent.list || userGift.pinned_to_top && !userGift.unsaved)));
            }
            if (list.hasLoadError()) {
                items.add(UItem.asButton(RETRY_GIFTS, getString(R.string.Retry)).accent());
            } else if (!list.endReached) {
                if (loaded == 0 && expected <= 0) {
                    if (initialLoadingView == null) {
                        initialLoadingView = new LoadingCell(getContext(), dp(28), GiftSheet.GiftCell.getProfileRowMinHeight());
                    }
                    items.add(UItem.asCustom(initialLoadingView, LayoutHelper.WRAP_CONTENT));
                } else {
                    final int rowRemaining = columns - loaded % columns;
                    final int placeholders = expected > 0 ? Math.min(rowRemaining, expected - loaded) : rowRemaining;
                    for (int i = 0; i < placeholders; ++i) {
                        items.add(LoadingGiftFactory.at(loaded + i, columns));
                    }
                }
            }
            if (parent.list == list && (loaded > 0 || list.endReached)) {
                items.add(UItem.asSpace(dp(20)));
                if (parent.dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) {
                    final UItem infoItem = TextFactory.asText(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider), Gravity.CENTER, 14, LocaleController.getString(R.string.ProfileGiftsInfo), false, dp(24), 0);
                    infoItem.object = resourcesProvider;
                    infoItem.object2 = Theme.key_windowBackgroundWhiteGrayText2;
                    items.add(infoItem);
                }
                items.add(UItem.asSpace(dp(24 + 48 + 10)));
            } else if (loaded > 0) {
                items.add(UItem.asSpace(dp(24 + 48 + 10)));
            }

            if (!items.isEmpty()) {
                items.add(0, UItem.asSpace(1, dp(hasTabs ? 42 : 12)));
            }

            if (parent != null) {
                parent.updateTabsY();
                parent.post(parent::updateTabsY);
            }
        }

        private static boolean sameGift(TLGen_SavedStarGift a, TLGen_SavedStarGift b) {
            return a != null && b != null && (a == b || a.msg_id == b.msg_id && a.saved_id == b.saved_id
                && (a.msg_id != 0 || a.saved_id != 0) && StarsController.eq(a, b));
        }

        private boolean isPressedGift(TLGen_SavedStarGift gift) {
            return pressedList == list && sameGift(pressedGift, gift);
        }

        private int liveGiftIndex(View view) {
            if (!(view instanceof GiftSheet.GiftCell cell) || list == null || !view.isEnabled()
                    || !view.isAttachedToWindow() || view.getParent() != listView) return -1;
            int position = listView.getChildAdapterPosition(view);
            int index = position - 1;
            if (index < 0 || index >= list.gifts.size()) return -1;
            UItem item = listView.adapter.getItem(position);
            TLGen_SavedStarGift gift = list.gifts.get(index);
            return item != null && item.object == gift && sameGift(cell.getSavedGift(), gift) ? index : -1;
        }

        private TLGen_SavedStarGift liveGift(View view) {
            int index = liveGiftIndex(view);
            return index < 0 ? null : list.gifts.get(index);
        }

        private TLGen_SavedStarGift collectionActionGift(View view, TLGen_SavedStarGift openedGift,
                StarsController.GiftsList collection, boolean wasMember) {
            TLGen_SavedStarGift current = liveGift(view);
            if (!StarsController.eq(openedGift, current) || collection.contains(current) != wasMember) return null;
            return current;
        }

        private boolean canClickGift(TLGen_SavedStarGift gift) {
            return gift != null && (!reordering || !isCollection && gift.gift instanceof TL_stars.TL_starGiftUnique);
        }

        private boolean dispatchGiftAction(View view, boolean longClick, boolean fromTouch) {
            TLGen_SavedStarGift gift = liveGift(view);
            if (gift == null || fromTouch && !isPressedGift(gift)) return false;
            int position = listView.getChildAdapterPosition(view);
            UItem item = listView.adapter.getItem(position);
            if (longClick) return onItemLongPress(item, view, position, 0, 0);
            if (!canClickGift(gift)) return false;
            onItemClick(item, view, position, 0, 0);
            return true;
        }

        private final View.AccessibilityDelegate giftAccessibility = new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                TLGen_SavedStarGift gift = liveGift(host);
                if (!canClickGift(gift)) {
                    info.setClickable(false);
                    info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
                }
                if (gift != null) {
                    info.setLongClickable(true);
                    info.addAction(AccessibilityNodeInfo.ACTION_LONG_CLICK);
                }
            }

            @Override
            public boolean performAccessibilityAction(View host, int action, Bundle args) {
                boolean longClick = action == AccessibilityNodeInfo.ACTION_LONG_CLICK;
                if (!longClick && action != AccessibilityNodeInfo.ACTION_CLICK) {
                    return super.performAccessibilityAction(host, action, args);
                }
                if (!dispatchGiftAction(host, longClick, false)) return false;
                host.sendAccessibilityEvent(longClick ? AccessibilityEvent.TYPE_VIEW_LONG_CLICKED : AccessibilityEvent.TYPE_VIEW_CLICKED);
                return true;
            }
        };

        public void onItemClick(UItem item, View view, int position, float x, float y) {
            if (list == null) return;
            if (item.object instanceof TLGen_SavedStarGift) {
                final TLGen_SavedStarGift userGift = (TLGen_SavedStarGift) item.object;
                if (reordering) {
                    if (isCollection) return;
                    if (!(userGift.gift instanceof TL_stars.TL_starGiftUnique)) {
                        return;
                    }
                    final boolean newPinned = !userGift.pinned_to_top;
                    if (newPinned && userGift.unsaved) {
                        userGift.unsaved = false;

                        final TLMethod_payments_saveStarGift req = new TLMethod_payments_saveStarGift();
                        req.stargift = list.getInput(userGift);
                        req.unsave = userGift.unsaved;
                        ConnectionsManager.getInstance(currentAccount).sendRequest(req, null, ConnectionsManager.RequestFlagInvokeAfter);
                    }
                    if (list.togglePinned(userGift, newPinned, true)) {
                        BulletinFactory.of(parent.fragment)
                            .createSimpleBulletin(R.raw.chats_infotip, LocaleController.formatPluralStringComma("GiftsPinLimit", MessagesController.getInstance(currentAccount).config.stargiftsPinnedToTopLimit.get()))
                            .show();
                    }
                    if (newPinned) {
                        listView.scrollToPosition(0);
                    }
                } else {
                    new StarGiftSheet(getContext(), currentAccount, parent.dialogId, resourcesProvider)
                        .setOnGiftUpdatedListener(() -> {
                            update(false);
                        })
                        .setOnBoughtGift((boughtGift, dialogId, fragmentsImmediately) -> {
                            list.gifts.remove(userGift);
                            update(true);

                            if (dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) {
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleBulletin(boughtGift.getDocument(), getString(R.string.BoughtResoldGiftTitle), formatString(R.string.BoughtResoldGiftText, boughtGift.title + " #" + LocaleController.formatNumber(boughtGift.num, ',')))
                                    .hideAfterBottomSheet(false)
                                    .show();
                            } else {
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleBulletin(boughtGift.getDocument(), getString(R.string.BoughtResoldGiftToTitle), formatString(R.string.BoughtResoldGiftToText, DialogObject.getShortName(currentAccount, dialogId)))
                                    .hideAfterBottomSheet(false)
                                    .show();
                            }
                            if (LaunchActivity.instance != null) {
                                LaunchActivity.instance.getFireworksOverlay().start(true);
                            }
                        })
                        .set(userGift, list)
                        .show();
                }
            }
        }

        public boolean onItemLongPress(UItem item, View view, int position, float x, float y) {
            if (list == null) return false;
            if (view instanceof GiftSheet.GiftCell && item.object instanceof TLGen_SavedStarGift) {
                final GiftSheet.GiftCell cell = (GiftSheet.GiftCell) view;
                final TLGen_SavedStarGift savedStarGift = (TLGen_SavedStarGift) item.object;
                final ItemOptions o = ItemOptions.makeOptions(parent.fragment, view, true);
                parent.currentMenu = o;
                if (parent.collections.isMine() && (isCollection || parent.collections.getCollections().size() > 0 || true)) {
                    final ItemOptions so = o.makeSwipeback();
                    so.add(R.drawable.ic_ab_back, getString(R.string.Back), () -> {
                        o.closeSwipeback();
                    });
                    so.addGap();

                    final ScrollView collectionsScrollView = new ScrollView(getContext()) {
                        @Override
                        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                            super.onMeasure(
                                widthMeasureSpec,
                                MeasureSpec.makeMeasureSpec(Math.min(dp(260), MeasureSpec.getSize(heightMeasureSpec)), MeasureSpec.getMode(heightMeasureSpec))
                            );
                        }
                    };
                    final LinearLayout collectionsLayout = new LinearLayout(getContext());
                    collectionsScrollView.addView(collectionsLayout);
                    collectionsLayout.setOrientation(LinearLayout.VERTICAL);
                    so.addView(collectionsScrollView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

                    if (parent.collections.getCollections().size() + 1 < MessagesController.getInstance(currentAccount).config.stargiftsCollectionsLimit.get()) {
                        final ActionBarMenuSubItem subitem = new ActionBarMenuSubItem(getContext(), false, false, resourcesProvider);
                        subitem.setPadding(dp(18), 0, dp(18), 0);
                        subitem.setColorKeys(Theme.key_actionBarDefaultSubmenuItem, Theme.key_actionBarDefaultSubmenuItemIcon);
                        subitem.setSelectorColorKey(Theme.key_actionBarDefaultSubmenuItem, .12f);
                        subitem.setTextAndIcon(getString(R.string.Gift2NewCollection), R.drawable.menu_folder_add);
                        subitem.setOnClickListener(v -> {
                            o.dismiss();
                            parent.openEnterNameAlert(null, name -> {
                                parent.collections.createCollection(name, collection -> {
                                    parent.collections.addGift(collection.collection_id, savedStarGift, true);
                                    parent.fillTabs(true);
                                    parent.tabsView.scrollToTab(collection.collection_id, 1 + parent.collections.indexOf(collection.collection_id));
                                    if (parent.fragment instanceof ProfileActivity) {
                                        ((ProfileActivity) parent.fragment).scrollToSharedMedia(true);
                                    }
                                    parent.updateTabsShown(true);

                                    BulletinFactory.of(parent.fragment)
                                        .createSimpleMultiBulletin(
                                            savedStarGift.gift.getDocument(),
                                            AndroidUtilities.replaceTags(formatString(R.string.Gift2AddedToCollection, getGiftName(savedStarGift.gift), collection.title))
                                        )
                                        .show();
                                });
                            });
                        });
                        collectionsLayout.addView(subitem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                    }
                    for (final TLGen_StarGiftCollection collection : parent.collections.getCollections()) {
                        final StarsController.GiftsList list = parent.collections.getListById(collection.collection_id);
                        final boolean contains = list.contains(savedStarGift);
                        final ActionBarMenuSubItem subitem = new ActionBarMenuSubItem(getContext(), 2, false, false, resourcesProvider);
                        subitem.setChecked(contains);
                        subitem.setPadding(dp(18), 0, dp(18), 0);
                        subitem.setColorKeys(Theme.key_actionBarDefaultSubmenuItem, Theme.key_actionBarDefaultSubmenuItemIcon);
                        subitem.setSelectorColorKey(Theme.key_actionBarDefaultSubmenuItem, .12f);
                        if (collection.icon != null) {
                            AnimatedEmojiDrawable drawable = new AnimatedEmojiDrawable(AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW, currentAccount, collection.icon) {
                                @Override
                                public int getIntrinsicHeight() {
                                    return dp(24);
                                }
                                @Override
                                public int getIntrinsicWidth() {
                                    return dp(24);
                                }
                            };
                            drawable.addViewListening(subitem.getImageView());
                            subitem.setTextAndIcon(collection.title, 0, drawable);
                        } else {
                            subitem.setTextAndIcon(collection.title, R.drawable.msg_folders);
                        }
                        subitem.setOnClickListener(v -> {
                            TLGen_SavedStarGift current = collectionActionGift(view, savedStarGift, list, contains);
                            if (current == null || parent.collections.findById(collection.collection_id) == null) {
                                o.dismiss();
                                return;
                            }
                            if (!contains) {
                                parent.collections.addGift(collection.collection_id, current, true);
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleMultiBulletin(
                                        current.gift.getDocument(),
                                        AndroidUtilities.replaceTags(formatString(R.string.Gift2AddedToCollection, getGiftName(current.gift), collection.title))
                                    )
                                    .show();
                            } else {
                                parent.collections.removeGift(collection.collection_id, current);
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleMultiBulletin(
                                        current.gift.getDocument(),
                                        AndroidUtilities.replaceTags(formatString(R.string.Gift2RemovedFromCollection, getGiftName(current.gift), collection.title))
                                    )
                                    .show();
                            }
                            o.dismiss();
                            parent.updateTabsShown(true);
                        });
                        collectionsLayout.addView(subitem, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
                    }

                    o.add(R.drawable.msg_addfolder, getString(R.string.Gift2AddToCollection), () -> {
                        o.openSwipeback(so);
                    });
                    o.addGap();
                }
                if (savedStarGift.gift instanceof TL_stars.TL_starGiftUnique) {
                    if (parent.canReorder() && !isCollection && (!savedStarGift.unsaved || !savedStarGift.pinned_to_top)) {
                        o.add(savedStarGift.pinned_to_top ? R.drawable.msg_unpin : R.drawable.msg_pin, savedStarGift.pinned_to_top ? getString(R.string.Gift2Unpin) : getString(R.string.Gift2Pin), () -> {
                            if (savedStarGift.unsaved) {
                                savedStarGift.unsaved = false;
                                cell.setStarsGift(savedStarGift, true, false);

                                final TLMethod_payments_saveStarGift req = new TLMethod_payments_saveStarGift();
                                req.stargift = list.getInput(savedStarGift);
                                req.unsave = savedStarGift.unsaved;
                                ConnectionsManager.getInstance(currentAccount).sendRequest(req, null, ConnectionsManager.RequestFlagInvokeAfter);
                            }

                            final boolean newPinned = !savedStarGift.pinned_to_top;
                            if (list.togglePinned(savedStarGift, newPinned, false)) {
                                new UnpinSheet(getContext(), parent.dialogId, savedStarGift, resourcesProvider, () -> {
                                    ((GiftSheet.GiftCell) view).setPinned(newPinned, true);
                                    listView.scrollToPosition(0);
                                    return BulletinFactory.of(parent.fragment);
                                }).show();
                                return;
                            } else if (newPinned) {
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleBulletin(R.raw.ic_pin, getString(R.string.Gift2PinnedTitle), getString(R.string.Gift2PinnedSubtitle))
                                    .show();
                            } else {
                                BulletinFactory.of(parent.fragment)
                                    .createSimpleBulletin(R.raw.ic_unpin, getString(R.string.Gift2Unpinned))
                                    .show();
                            }
                            ((GiftSheet.GiftCell) view).setPinned(newPinned, true);
                            listView.scrollToPosition(0);
                        });
                        o.addIf(savedStarGift.pinned_to_top, R.drawable.tabs_reorder, getString(R.string.Gift2Reorder), () -> {
                            setReordering(true);
                        });
                    } else if (parent.canReorder() && isCollection) {
                        o.add(R.drawable.tabs_reorder, getString(R.string.Gift2Reorder), () -> {
                            setReordering(true);
                        });
                    }

                    final TL_stars.TL_starGiftUnique gift = (TL_stars.TL_starGiftUnique) savedStarGift.gift;
                    final String link;
                    if (savedStarGift.gift.slug != null) {
                        link = MessagesController.getInstance(currentAccount).linkPrefix + "/nft/" + savedStarGift.gift.slug;
                    } else {
                        link = null;
                    }
                    if (isMineWithActions(currentAccount, DialogObject.getPeerDialogId(gift.owner_id))) {
                        final boolean worn = StarGiftSheet.isWorn(currentAccount, gift);
                        o.add(worn ? R.drawable.menu_takeoff : R.drawable.menu_wear, getString(worn ? R.string.Gift2Unwear : R.string.Gift2Wear), () -> {
                            new StarGiftSheet(getContext(), currentAccount, parent.dialogId, resourcesProvider) {
                                @Override
                                public BulletinFactory getBulletinFactory() {
                                    return BulletinFactory.of(parent.fragment);
                                }
                            }
                                .set(savedStarGift, null)
                                .toggleWear(false);
                        });
                    }
                    o.addIf(link != null, R.drawable.msg_link2, getString(R.string.CopyLink), () -> {
                        AndroidUtilities.addToClipboard(link);
                        BulletinFactory.of(parent.fragment)
                            .createCopyLinkBulletin(false)
                            .show();
                    });
                    o.addIf(link != null, R.drawable.msg_share, getString(R.string.ShareFile), () -> {
                        new StarGiftSheet(getContext(), currentAccount, parent.dialogId, resourcesProvider) {
                            @Override
                            public BulletinFactory getBulletinFactory() {
                                return BulletinFactory.of(parent.fragment);
                            }
                        }
                            .set(savedStarGift, null)
                            .onSharePressed(null);
                    });
                } else if (parent.canReorder() && isCollection) {
                    o.add(R.drawable.tabs_reorder, getString(R.string.Gift2Reorder), () -> {
                        setReordering(true);
                    });
                }
                if (isMineWithActions(currentAccount, parent.dialogId)) {
                    o.add(savedStarGift.unsaved ? R.drawable.msg_message : R.drawable.menu_hide_gift, getString(savedStarGift.unsaved ? R.string.Gift2ShowGift : R.string.Gift2HideGift), () -> {
                        if (!isCollection && savedStarGift.pinned_to_top && !savedStarGift.unsaved) {
                            cell.setPinned(false, true);
                            list.togglePinned(savedStarGift, false, false);
                        }

                        savedStarGift.unsaved = !savedStarGift.unsaved;
                        cell.setStarsGift(savedStarGift, true, isCollection);
                        parent.collections.updateGiftsUnsaved(savedStarGift, savedStarGift.unsaved);

                        final TLMethod_payments_saveStarGift req = new TLMethod_payments_saveStarGift();
                        req.stargift = list.getInput(savedStarGift);
                        req.unsave = savedStarGift.unsaved;
                        ConnectionsManager.getInstance(currentAccount).sendRequest(req, null);
                    });
                }
                if (savedStarGift.gift instanceof TL_stars.TL_starGiftUnique) {
                    final TL_stars.TL_starGiftUnique gift = (TL_stars.TL_starGiftUnique) savedStarGift.gift;
                    final long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
                    final boolean canTransfer = DialogObject.getPeerDialogId(gift.owner_id) == selfId;
                    o.addIf(canTransfer, R.drawable.menu_transfer, getString(R.string.Gift2TransferOption), () -> {
                        new StarGiftSheet(getContext(), currentAccount, parent.dialogId, resourcesProvider) {
                            @Override
                            public BulletinFactory getBulletinFactory() {
                                return BulletinFactory.of(parent.fragment);
                            }
                        }
                            .set(savedStarGift, null)
                            .openTransfer();
                    });
                }
                if (parent.collections.isMine() && isCollection) {
                    o.add(R.drawable.msg_removefolder, getString(R.string.Gift2RemoveFromCollection), true, () -> {
                        parent.collections.removeGift(list.collectionId, savedStarGift);
                        o.dismiss();
                        parent.updateTabsShown(true);

                        final TLGen_StarGiftCollection collection = parent.collections.findById(list.collectionId);
                        if (collection != null) {
                            BulletinFactory.of(parent.fragment)
                                .createSimpleMultiBulletin(
                                    savedStarGift.gift.getDocument(),
                                    AndroidUtilities.replaceTags(formatString(R.string.Gift2RemovedFromCollection, getGiftName(savedStarGift.gift), collection.title))
                                )
                                .show();
                        }
                    }).makeMultiline(false).cutTextInFancyHalf();
                }
                if (o.getItemsCount() <= 0) {
                    return false;
                }
                o.setGravity(Gravity.RIGHT);
                o.setBlur(true);
                o.allowMoveScrim();
                final int min = Math.min(AndroidUtilities.displaySize.x, AndroidUtilities.displaySize.y);
                o.animateToSize(min - dp(32), (int) (min * .6f));
                o.hideScrimUnder();
                o.forceBottom(true);
                o.show();
                ((GiftSheet.GiftCell) view).imageView.getImageReceiver().startAnimation(true);
                return true;
            }
            return false;
        }

        public void updateColors() {
            if (emptyView1 != null) {
                emptyView1Title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
                emptyView1Button.setTextColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
            } else {
                emptyView2Title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider));
                emptyView2Subtitle.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText, resourcesProvider));
                emptyView2Button.updateColors();
            }
        }
    }

    protected boolean isProfileExpanded() {
        return visibleHeight > 0 && visibleHeight < getHeight();
    }

    public boolean canScroll(boolean forward) {
        if (viewPager.isPageTransitionRunning() || viewPager.getViewPages()[1] != null || tabsView.isAnimatingIndicator()) return false;
        if (forward)
            return viewPager.getCurrentPosition() >= collections.getCollections().size();
        return viewPager.getCurrentPosition() <= 0;
    }

    private final ViewPagerFixed.Adapter giftsAdapter;

    public ProfileGiftsContainer(
        BaseFragment fragment,
        Context context,
        int currentAccount,
        long did,
        Theme.ResourcesProvider resourcesProvider,
        BlurredBackgroundDrawableViewFactory buttonGlassFactory
    ) {
        this(fragment, context, currentAccount, did, resourcesProvider, buttonGlassFactory, false);
    }

    public ProfileGiftsContainer(
        BaseFragment fragment,
        Context context,
        int currentAccount,
        long did,
        Theme.ResourcesProvider resourcesProvider,
        BlurredBackgroundDrawableViewFactory buttonGlassFactory,
        boolean deferFirstPage
    ) {
        super(context);
        this.fragment = fragment;

        this.currentAccount = currentAccount;
        if (DialogObject.isEncryptedDialog(did)) {
            TLRPC.EncryptedChat encryptedChat = MessagesController.getInstance(currentAccount).getEncryptedChat(DialogObject.getEncryptedChatId(did));
            if (encryptedChat != null) {
                this.dialogId = encryptedChat.user_id;
            } else {
                this.dialogId = did;
            }
        } else {
            this.dialogId = did;
        }
        this.list = StarsController.getInstance(currentAccount).getProfileGiftsList(dialogId);
        this.collections = StarsController.getInstance(currentAccount).getProfileGiftCollectionsList(dialogId, true);
        this.collections.all = list;
        this.list.shown = true;
        if (fragment instanceof ProfileActivity && ((ProfileActivity) fragment).openGiftsUpgradable) {
            this.list.setFilters(StarsController.GiftsList.INCLUDE_TYPE_UPGRADABLE_FLAG |
                StarsController.GiftsList.INCLUDE_VISIBILITY_DISPLAYED_FLAG | StarsController.GiftsList.INCLUDE_VISIBILITY_HIDDEN_FLAG);
        } else {
            this.list.resetFilters();
        }
        this.list.load();
        this.resourcesProvider = resourcesProvider;

        viewPager = new ViewPagerFixed(context, resourcesProvider) {
            @Override
            public void onTabAnimationUpdate(boolean manual) {
                super.onTabAnimationUpdate(manual);
                updateButton();
                if (fragment instanceof ProfileActivity) {
                    ((ProfileActivity) fragment).updateSelectedMediaTabText();
                    View v = fragment.getFragmentView();
                    if (v != null) {
                        v.invalidate();
                    }
                }
                updateTabsY();
            }

            @Override
            protected void onItemSelected(View currentPage, View oldPage, int position, int oldPosition) {
                super.onItemSelected(currentPage, oldPage, position, oldPosition);
                if (currentPage instanceof Page page && page.previewFromTop) {
                    page.alignWithTabs();
                    page.previewFromTop = false;
                    if (page.list != null) scrollAnchors.remove(page.list.collectionId);
                    page.updateRefreshDepth();
                }
            }

            private void finishCollectionScroll(int position) {
                if (position != 0) return;
                final RecyclerListView row = ProfileGiftsContainer.this.tabsView.getTabsContainer();
                int start = row.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? 1 : -1;
                if (row.getScrollState() == RecyclerView.SCROLL_STATE_SETTLING && !row.canScrollHorizontally(start)) {
                    row.stopScroll();
                }
            }

            @Override
            protected void onScrollEnd() {
                super.onScrollEnd();
                finishCollectionScroll(getCurrentPosition());
            }

            @Override
            protected void onTabScrollEnd(int position) {
                super.onTabScrollEnd(position);
                finishCollectionScroll(position);
                updateTabsY();
                updateButton();
                if (fragment instanceof ProfileActivity) {
                    ((ProfileActivity) fragment).updateSelectedMediaTabText();
                }
            }

            @Override
            protected boolean canScroll(MotionEvent e) {
                return !isReordering();
            }

            @Override
            protected void addMoreTabs() {
                if (canAdd() && tabsView != null) {
                    if (addCollectionTabText == null) {
                        final SpannableStringBuilder sb = new SpannableStringBuilder("+ " + getString(R.string.Gift2NewCollection));
                        final ColoredImageSpan span = new ColoredImageSpan(R.drawable.poll_add_plus);
                        span.spaceScaleX = .8f;
                        sb.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        addCollectionTabText = sb;
                    }
                    tabsView.addTab(-1, addCollectionTabText);
                }
            }
        };
        viewPager.setAllowDisallowInterceptTouch(true);
        viewPager.setAdjacentGesture(new ViewPagerFixed.AdjacentGesture() {
            @Override
            public boolean limitToOnePage(MotionEvent down) {
                return true;
            }

            @Override
            public void reset() {
                viewPager.checkTabsAnimationInProgress();
            }

            @Override
            public boolean acceptsPagerEdge(int position, boolean physicalForward, MotionEvent event) {
                return false;
            }

            @Override
            public boolean enterFromPager(MotionEvent event, float overflowX, android.view.VelocityTracker history) {
                return false;
            }
        });
        giftsAdapter = new ViewPagerFixed.Adapter() {
            @Override
            public int getItemCount() {
                return 1 + collections.getCollections().size();
            }

            @Override
            public View createView(int viewType) {
                if (viewType == -1) {
                    return null;
                }
                final Page page = new Page(ProfileGiftsContainer.this, currentAccount, resourcesProvider);
                if (glassEngine != null) {
                    glassEngine.addScrolledView(page.listView);
                }
                return page;
            }

            @Override
            public int getItemId(int position) {
                if (position == 0) return -2;
                return collections.getCollections().get(position - 1).collection_id;
            }

            @Override
            public void bindView(View view, int position, int viewType) {
                final Page page = (Page) view;
                final StarsController.GiftsList thisList;
                final boolean isCollection;
                if (viewType == 0) {
                    isCollection = false;
                    thisList = list;
                } else {
                    isCollection = true;
                    thisList = collections.getListByIndex(position - 1);
                }
                page.bind(isCollection, thisList);
                page.setVisibleHeight(visibleHeight);
            }

            @Override
            public int getItemViewType(int position) {
                if (position == 0)
                    return 0;
                return 1;
            }

            @Override
            public CharSequence getItemTitle(int position) {
                if (position == 0) {
                    return getString(R.string.Gift2CollectionAll);
                }

                final TLGen_StarGiftCollection collection = collections.getCollections().get(position - 1);
                if (collection == null) {
                    return null;
                }
                final SpannableStringBuilder sb = new SpannableStringBuilder(collection.title);
                if (collection.icon != null) {
                    final TextPaint textPaint = new SystemTextPaint(Paint.ANTI_ALIAS_FLAG);
                    textPaint.setTextSize(dp(16));
                    final SpannableStringBuilder emoji = new SpannableStringBuilder("e ");
                    final AnimatedEmojiSpan span = new AnimatedEmojiSpan(collection.icon, textPaint.getFontMetricsInt());
                    emoji.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.insert(0, emoji);
                }
                return sb;
            }

            @Override
            public boolean canReorder(int position) {
                return position > 0 && position < getItemCount();
            }

            @Override
            public void applyReorder(ArrayList<Integer> itemIds) {
                final ArrayList<Integer> collectionIds = new ArrayList<>();
                for (final int itemId : itemIds) {
                    if (itemId == -1 || itemId == -2) continue;
                    collectionIds.add(itemId);
                }
                collections.reorder(collectionIds);

                fillTabs(false);
            }
        };
        if (!deferFirstPage) {
            viewPager.setAdapter(giftsAdapter);
        }
        addView(viewPager, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL));

        tabsView = viewPager.createTabsView(true, 10);
        tabsView.setColors(
            Theme.key_profile_tabSelectedLine,
            Theme.key_windowBackgroundWhiteBlackText,
            Theme.key_profile_tabText,
            Theme.key_profile_tabSelector,
            Theme.key_actionBarDefault
        );
        tabsView.setPadding(dp(8), 0, dp(8), 0);
        tabsView.setClipToPadding(false);
        tabsView.tabMarginDp = 12;
        tabsView.setPreTabClick((id, pos) -> {
            resetReordering();
            if (id == -1) {
                createCollection();
                return true;
            }
            scrollAnchors.remove(pos == 0 ? 0 : id);
            return false;
        });
        tabsView.setOnTabLongClick((page, view) -> {
            if (page == -1 || page == -2 || page == 0 || reorderingCollections)
                return false;

            int _index = -1;
            TLGen_StarGiftCollection _collection = null;
            for (int i = 0; i < collections.getCollections().size(); ++i) {
                if (collections.getCollections().get(i).collection_id == page) {
                    _index = i;
                    _collection = collections.getCollections().get(i);
                    break;
                }
            }
            final int index = _index;
            final TLGen_StarGiftCollection collection = _collection;

            final String username = DialogObject.getPublicUsername(MessagesController.getInstance(currentAccount).getUserOrChat(dialogId));
            final boolean isMine = collections.isMine();
            if (TextUtils.isEmpty(username) && !isMine) {
                return false;
            }

            currentMenu = ItemOptions.makeOptions(fragment, view)
                .setScrimViewBackground(new Drawable() {
                    private final Drawable bg = Theme.createRoundRectDrawable(dp(16), dp(16), backgroundColor);
                    private final Rect bgBounds = new Rect();
                    @Override
                    public void draw(@NonNull Canvas canvas) {
                        bgBounds.set(getBounds());
                        bgBounds.inset(dp(2), dp(8));
                        bg.setBounds(bgBounds);
                        bg.draw(canvas);
                    }
                    @Override
                    public void setAlpha(int alpha) {
                        bg.setAlpha(alpha);
                    }
                    @Override
                    public void setColorFilter(@Nullable ColorFilter colorFilter) {}
                    @Override
                    public int getOpacity() {
                        return PixelFormat.TRANSPARENT;
                    }
                })
                .addIf(isMine, R.drawable.menu_gift_add, getString(R.string.Gift2CollectionsAdd), this::addGifts)
                .addIf(!TextUtils.isEmpty(username), R.drawable.msg_share, getString(R.string.Gift2CollectionsShare), () -> {
                    final String link = MessagesController.getInstance(currentAccount).linkPrefix + "/" + username + "/c/" + collection.collection_id;
                    new ShareAlert(context, null, link, false, link, false, resourcesProvider) {
                        @Override
                        protected void onSend(LongSparseArray<TLGen_Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                            if (!showToast) return;
                            final BulletinFactory bulletinFactory = BulletinFactory.of(fragment);
                            if (bulletinFactory != null) {
                                if (dids.size() == 1) {
                                    long did = dids.keyAt(0);
                                    if (did == UserConfig.getInstance(currentAccount).clientUserId) {
                                        bulletinFactory.createSimpleBulletin(R.raw.saved_messages, AndroidUtilities.replaceTags(LocaleController.formatString(R.string.GiftCollectionSharedToSavedMessages)), Bulletin.DURATION_PROLONG).hideAfterBottomSheet(false).show();
                                    } else if (did < 0) {
                                        final TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-did);
                                        bulletinFactory.createSimpleBulletin(R.raw.forward, AndroidUtilities.replaceTags(LocaleController.formatString(R.string.GiftCollectionSharedTo, topic != null ? topic.title : chat.title)), Bulletin.DURATION_PROLONG).hideAfterBottomSheet(false).show();
                                    } else {
                                        final TLGen_User user = MessagesController.getInstance(currentAccount).getUser(did);
                                        bulletinFactory.createSimpleBulletin(R.raw.forward, AndroidUtilities.replaceTags(LocaleController.formatString(R.string.GiftCollectionSharedTo, user.first_name)), Bulletin.DURATION_PROLONG).hideAfterBottomSheet(false).show();
                                    }
                                } else {
                                    bulletinFactory.createSimpleBulletin(R.raw.forward, AndroidUtilities.replaceTags(LocaleController.formatPluralString("GiftCollectionSharedToManyChats", dids.size(), dids.size()))).hideAfterBottomSheet(false).show();
                                }
                                try {
                                    performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                                } catch (Exception ignored) {}
                            }
                        }
                    }
                        .show();
                })
                .addIf(isMine, R.drawable.msg_edit, getString(R.string.Gift2CollectionsRename), () -> {
                    openEnterNameAlert(collection.title, newName -> {
                        collections.rename(collection.collection_id, newName);
                        collection.title = newName;
                        fillTabs(true);
                    });
                })
                .addIf(isMine, R.drawable.tabs_reorder, getString(R.string.Gift2CollectionsReorder), () -> {
                    setReorderingCollections(true);
                })
                .addIf(isMine, R.drawable.msg_delete, getString(R.string.Gift2CollectionsDelete), true, () -> {
                    if (index != -1) {
                        collections.removeCollection(collection.collection_id);
                        fillTabs(true);
                        updateTabsShown(true);
                    }
                });
            currentMenu.show();
            return true;
        });
//        tabsView.setBackgroundColor(backgroundColor);
        addView(tabsView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 42, Gravity.TOP));

        final ProfileActivity.Button2 button2 = this.button2 = new ProfileActivity.Button2(context);
        BlurredBackgroundDrawable drawable = buttonGlassFactory.create(button2, new BlurredBackgroundColorProviderThemed(resourcesProvider, Theme.key_windowBackgroundWhite));
        drawable.setPadding(dp(8));
        drawable.setRadius(dp(22));
        button2.setBackground(drawable);
        ScaleStateListAnimator.apply(button2, .02f, 1.2f);

        buttonContainer = new FrameLayout(context);
        // buttonContainer.setVisibility(INVISIBLE);

        FrameLayout.LayoutParams lp = LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 60, Gravity.FILL_HORIZONTAL | Gravity.BOTTOM);
        lp.bottomMargin += AndroidUtilities.navigationBarHeight;
        addView(buttonContainer, lp);

        buttonContainer.addView(button2, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 60, Gravity.CENTER_HORIZONTAL));

        bulletinContainer = new FrameLayout(context);

        checkboxLayout = new LinearLayout(context);
        checkboxLayout.setPadding(dp(12), dp(8), dp(12), dp(8));
        checkboxLayout.setClipToPadding(false);
        checkboxLayout.setOrientation(LinearLayout.HORIZONTAL);
        ThemeBind.selectorBackground(checkboxLayout, Theme.createRadSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 24, 24), null, ThemeBind.of(Theme.key_listSelector), resourcesProvider);
        checkbox = new CheckBox2(context, 24, resourcesProvider);
        checkbox.setColor(Theme.key_radioBackgroundChecked, Theme.key_checkboxDisabled, Theme.key_checkboxCheck);
        checkbox.setDrawUnchecked(true);
        checkbox.setChecked(false, false);
        checkbox.setDrawBackgroundAsArc(10);
        checkboxLayout.addView(checkbox, LayoutHelper.createLinear(26, 26, Gravity.CENTER_VERTICAL, 0, 0, 0, 0));
        checkboxTextView = new TextView(context);
        ThemeBind.textColor(checkboxTextView, Theme.key_dialogTextBlack, resourcesProvider);
        checkboxTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        checkboxTextView.setText(LocaleController.getString(R.string.Gift2ChannelNotify));
        checkboxLayout.addView(checkboxTextView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 9, 0, 0, 0));
        button2.addView(checkboxLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 38, Gravity.CENTER, 0, 6, 0, 6));
        ScaleStateListAnimator.apply(checkboxLayout, 0.025f, 1.5f);
        checkboxLayout.setOnClickListener(v -> {
            checkbox.setChecked(!checkbox.isChecked(), true);
            final boolean willBeNotified = checkbox.isChecked();
            BulletinFactory.of(fragment)
                .createSimpleBulletinDetail(willBeNotified ? R.raw.silent_unmute : R.raw.silent_mute, getString(willBeNotified ? R.string.Gift2ChannelNotifyChecked : R.string.Gift2ChannelNotifyNotChecked))
                .show();

            list.chat_notifications_enabled = willBeNotified;
            if (checkboxRequestId >= 0) {
                ConnectionsManager.getInstance(currentAccount).cancelRequest(checkboxRequestId, true);
                checkboxRequestId = -1;
            }
            final TLMethod_payments_toggleChatStarGiftNotifications req = new TLMethod_payments_toggleChatStarGiftNotifications();
            req.peer = MessagesController.getInstance(currentAccount).getInputPeer(dialogId);
            req.enabled = willBeNotified;
            ConnectionsManager.getInstance(currentAccount).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                checkboxRequestId = -1;
                if (err != null) {
                    BulletinFactory.of(fragment).showForError(err);
                }
            }));
        });
        if (list.chat_notifications_enabled != null) {
            checkbox.setChecked(list.chat_notifications_enabled, false);
        }

        final TLGen_User user = MessagesController.getInstance(currentAccount).getUser(dialogId);
        final boolean sendToSpecificDialog = dialogId < 0 || user != null && !UserObject.isUserSelf(user) && !UserObject.isBot(user);

        final SpannableStringBuilder sb = new SpannableStringBuilder("G " + (sendToSpecificDialog ? (dialogId < 0 ? getString(R.string.ProfileGiftsSendChannel) : formatString(R.string.ProfileGiftsSendUser, DialogObject.getShortName(dialogId))) : getString(R.string.ProfileGiftsSend)));
        final ColoredImageSpan span = new ColoredImageSpan(R.drawable.filled_gift_simple);
        sb.setSpan(span, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sendGiftsToFriendsText = sb;

        final SpannableStringBuilder sb2 = new SpannableStringBuilder("+ " + getString(R.string.ProfileGiftsAdd));
        final ColoredImageSpan span2 = new ColoredImageSpan(R.drawable.filled_add_album);
        sb2.setSpan(span2, 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        addGiftsText = sb2;

        button = new ButtonWithCounterView(context, resourcesProvider);
        button.setUseWrapContent(true);
        button.setPadding(dp(16), 0, dp(16), 0);
        button.setRoundRadius(dp(19));
        button.setText(sendGiftsToFriendsText, false);
        button.setStateListAnimator(null);
        button2.addView(button, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER));
        button2.setOnClickListener(v -> {
            if (!collections.isMine() || viewPager.getCurrentPosition() == 0) {
                if (sendToSpecificDialog) {
                    new GiftSheet(getContext(), currentAccount, dialogId, null, null)
                        .setBirthday(BirthdayController.getInstance(currentAccount).isToday(dialogId))
                        .show();
                } else {
                    GiftRecipientSheet.open(BirthdayController.getInstance(currentAccount).getState());
                }
            } else {
                addGifts();
            }
        });

        button.setVisibility(canSwitchNotify() ? View.GONE : View.VISIBLE);
        checkboxLayout.setVisibility(canSwitchNotify() ? View.VISIBLE : View.GONE);
        buttonContainerHeightDp = 60;//canSwitchNotify() ? 50 : 10 + 48 + 10;

        addView(bulletinContainer, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 200, Gravity.FILL_HORIZONTAL | Gravity.BOTTOM));

        updateColors();
        updateTabsShown(false);
    }

    public void previewProfileSwipe() {
        final Page page = getCurrentPage();
        if (page == null || page.list == null || !page.canAlignWithTabs() || page.isPreviewingTop()) return;
        page.rememberScroll();
        profilePreviewList = page.list;
    }

    public void finishProfileSwipe(boolean selected) {
        if (profilePreviewList == null) return;
        final StarsController.GiftsList preview = profilePreviewList;
        profilePreviewList = null;
        final Page page = getCurrentPage();
        if (page == null || page.list != preview) return;
        if (selected) {
            scrollAnchors.remove(preview.collectionId);
            page.updateRefreshDepth();
        } else {
            page.restoreScroll = true;
            page.applyScroll();
        }
    }

    public void prepareFirstPage() {
        if (viewPager.adapter == null) {
            viewPager.setAdapter(giftsAdapter);
            getCurrentPage().updateColors();
            checkScrollToCollection();
        }
    }

    public void updateTabsShown(boolean animated) {
        final boolean shown = !collections.getCollections().isEmpty() || canAdd();
        if (viewPager.getViewPages() != null) {
            final View[] views = viewPager.getViewPages();
            for (View view : views) {
                if (view instanceof Page) {
                    ((Page) view).setHasTabs(shown);
                }
            }
        }
    }

    public float getTabsHeight() {
        float h = 0;
        if (viewPager.getViewPages() != null) {
            final View[] views = viewPager.getViewPages();
            for (View view : views) {
                if (view instanceof Page && view.getVisibility() == VISIBLE && view.getWidth() > 0) {
                    h += clamp01(1.0f - Math.abs(view.getTranslationX()) / view.getWidth()) * ((Page) view).getTabsHeight();
                }
            }
        }
        return h;
    }

    private float hasTabs() {
        float h = 0;
        if (viewPager.getViewPages() != null) {
            final View[] views = viewPager.getViewPages();
            for (View view : views) {
                if (view instanceof Page) {
                    h += ((Page) view).hasTabs ? 1 : 0;
                }
            }
        }
        return MathUtils.clamp(h, 0, 1);
    }

    public void updateTabsY() {
        if (tabsView == null) return;
        final float ty = Math.min(externalPaddingTop, getTabsHeight() - dp(42));
        final float alpha = clamp01(ilerp(ty - externalPaddingTop, -dp(42), 0));
        final float scale = lerp(0.9f, 1.0f, alpha);
        tabsView.setTranslationY(ty);
        tabsView.setScaleX(scale);
        tabsView.setScaleY(scale);
        tabsView.setAlpha(alpha * hasTabs());
    }

    public float getTabsVisibility() {
        return tabsView != null ? tabsView.getAlpha() : 0;
    }

    protected void updatedReordering(boolean reordering) {

    }

    private boolean reorderingCollections;

    public boolean isReordering() {
        if (reorderingCollections)
            return true;
        final Page currentPage = getCurrentPage();
        return currentPage != null && currentPage.isReordering();
    }

    public void setReordering(boolean reordering) {
        final Page currentPage = getCurrentPage();
        if (currentPage != null) {
            currentPage.setReordering(reordering);
        }
    }

    private int pendingScrollToCollectionId;
    public void scrollToCollectionId(int collectionId) {
        pendingScrollToCollectionId = collectionId;
        checkScrollToCollection();
    }

    private void checkScrollToCollection() {
        if (pendingScrollToCollectionId <= 0 || viewPager.adapter == null) return;
        final int index = visibleCollectionIndex(pendingScrollToCollectionId);
        if (index >= 0) {
            final int id = pendingScrollToCollectionId;
            pendingScrollToCollectionId = 0;
            if (viewPager.getCurrentPosition() != index + 1 || viewPager.getViewPages()[1] != null) {
                tabsView.scrollToTab(id, 1 + index);
            }
        } else if (collections.loaded) {
            pendingScrollToCollectionId = 0;
        }
    }

    private final Runnable sendCollectionsOrder = () -> {
        ProfileGiftsContainer.this.collections.sendOrder();
    };

    private ArrayList<Integer> collectionsSnapshot;

    private ArrayList<Integer> getCollectionIds() {
        final ArrayList<Integer> ids = new ArrayList<>();
        for (final TLGen_StarGiftCollection collection : collections.getCollections()) {
            ids.add(collection.collection_id);
        }
        return ids;
    }

    public void setReorderingCollections(boolean reordering) {
        setReorderingCollections(reordering, true);
    }

    private void setReorderingCollections(boolean reordering, boolean save) {
        if (this.reorderingCollections == reordering) return;
        if (reordering) {
            collectionsSnapshot = getCollectionIds();
        } else if (!save && collectionsSnapshot != null && !org.telegram.messenger.Utilities.restoreReorderSnapshot(collectionsSnapshot, getCollectionIds()).equals(getCollectionIds())) {
            collections.reorder(org.telegram.messenger.Utilities.restoreReorderSnapshot(collectionsSnapshot, getCollectionIds()));
            fillTabs(false);
        }
        this.reorderingCollections = reordering;
        updatedReordering(isReordering());
        tabsView.setReordering(reordering);
        if (!reordering) {
            AndroidUtilities.cancelRunOnUIThread(sendCollectionsOrder);
            if (save && (collectionsSnapshot == null || !org.telegram.messenger.Utilities.restoreReorderSnapshot(collectionsSnapshot, getCollectionIds()).equals(getCollectionIds()))) {
                AndroidUtilities.runOnUIThread(sendCollectionsOrder);
            }
            collectionsSnapshot = null;
        }
    }

    public void resetReordering() {
        final Page currentPage = getCurrentPage();
        if (currentPage != null) {
            currentPage.resetReordering();
        }
        setReorderingCollections(false);
    }

    public boolean hasReorderChanges() {
        final Page currentPage = getCurrentPage();
        if (currentPage != null && currentPage.hasReorderChanges()) {
            return true;
        }
        return reorderingCollections && collectionsSnapshot != null && !org.telegram.messenger.Utilities.restoreReorderSnapshot(collectionsSnapshot, getCollectionIds()).equals(getCollectionIds());
    }

    public void discardReordering() {
        final Page currentPage = getCurrentPage();
        if (currentPage != null) {
            currentPage.discardReordering();
        }
        setReorderingCollections(false, false);
    }

    public boolean canAdd() {
        if (!collections.isMine()) return false;
        return collections.getCollections().size() < MessagesController.getInstance(currentAccount).config.stargiftsCollectionsLimit.get();
    }

    private boolean shouldHideButton(int page) {
        if (page == 0) return false;
        final int index = page - 1;
        if (index < 0 || index >= collections.getCollections().size()) return true;
        final StarsController.GiftsList list = collections.getListByIndex(index);
        if (list == null) return true;
        return list.gifts.isEmpty();
    }

    private final BoolAnimator animatorBottomButtonVisibility = new BoolAnimator(0,
            (a, b, c, d) -> updateButton(),
            CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);

    public void updateButton() {
        if (viewPager == null) return;
        final float hide;
        if (viewPager.getCurrentPosition() == viewPager.getNextPosition()) {
            hide = shouldHideButton(viewPager.getCurrentPosition()) ? 1.0f : 0.0f;
        } else {
            hide = (
                (shouldHideButton(viewPager.getCurrentPosition()) ? 1.0f : 0.0f) * viewPager.getCurrentPositionAlpha() +
                (shouldHideButton(viewPager.getNextPosition()) ? 1.0f : 0.0f) * viewPager.getNextPositionAlpha()
            );
        }
        float ty = -buttonContainer.getTop() + visibleHeight - dp(buttonContainerHeightDp) - 1;
        final float bulletinTy = ty + (dp(10 + 48 + 10) + 2) * hide;

        animatorBottomButtonVisibility.setValue(visibleHeight > dp(184), true);

        final float factor = animatorBottomButtonVisibility.getFloatValue();
        ty = lerp(ty + dp(60), ty + dp(16) * hide, factor);
        final float alpha = factor * (1f - hide);

        bulletinContainer.setTranslationY(lerp(bulletinTy + dp(60), bulletinTy, factor) - dp(200));
        buttonContainer.setTranslationY(ty - buttonContainerOffset);
        buttonContainer.setAlpha(alpha);
        buttonContainer.setVisibility(alpha > 0 ? View.VISIBLE : View.INVISIBLE);
        button.setText(!collections.isMine() || viewPager.getPositionAnimated() < 0.5f ? sendGiftsToFriendsText : addGiftsText, true);
        Bulletin.updateCurrentPosition();
    }


    private int buttonContainerOffset;

    public void setButtonOffset(int offset) {
        if (buttonContainerOffset != offset) {
            buttonContainerOffset = offset;
            updateButton();
        }
    }

    public int getButtonBulletinOffset(View root) {
        if (root == null || buttonContainer == null || buttonContainer.getVisibility() != View.VISIBLE || buttonContainer.getAlpha() <= 0) return 0;
        if (!root.isAttachedToWindow() || !buttonContainer.isAttachedToWindow()
                || root.getWindowToken() != buttonContainer.getWindowToken()) return 0;
        final int[] rootLocation = new int[2], buttonLocation = new int[2];
        root.getLocationInWindow(rootLocation);
        buttonContainer.getLocationInWindow(buttonLocation);
        return Math.max(0, (int) ((rootLocation[1] + root.getHeight() - buttonLocation[1]) * buttonContainer.getAlpha()));
    }
    public int getBottomOffset() {
        float ty = buttonContainer.getTranslationY();
        ty -= -buttonContainer.getTop() + Math.max(dp(240), visibleHeight) - dp(buttonContainerHeightDp) - 1;
        if (visibleHeight < dp(240)) {
            ty += Math.min(dp(240) - visibleHeight, dp(buttonContainerHeightDp));
        }
        return (int) (dp(buttonContainerHeightDp) - ty);
    }

    public boolean canFilter() {
        return true;
    }

    public boolean canFilterHidden() {
        if (dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) return true;
        if (dialogId >= 0) return false;
        final TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-dialogId);
        return ChatObject.canUserDoAction(chat, ChatObject.ACTION_POST);
    }

    public boolean canReorder() {
        if (dialogId >= 0) return dialogId == 0 || dialogId == UserConfig.getInstance(currentAccount).getClientUserId();
        final TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-dialogId);
        return ChatObject.canUserDoAction(chat, ChatObject.ACTION_POST);
    }

    public boolean canSwitchNotify() {
        if (dialogId >= 0) return false;
        return list.chat_notifications_enabled != null;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.starUserGiftsLoaded) {
            if ((Long) args[0] != dialogId) return;

            button.setVisibility(canSwitchNotify() ? View.GONE : View.VISIBLE);
            checkboxLayout.setVisibility(canSwitchNotify() ? View.VISIBLE : View.GONE);
            buttonContainerHeightDp = 60; // canSwitchNotify() ? 50 : 10 + 48 + 10;
            if (list.chat_notifications_enabled != null) {
                checkbox.setChecked(list.chat_notifications_enabled, true);
            }
            updateButton();
        } else if (id == NotificationCenter.starUserGiftCollectionsLoaded) {
            if ((Long) args[0] != dialogId) return;
            fillTabs(true);
            updateTabsShown(true);
            updateButton();
        } else if (id == NotificationCenter.updateInterfaces) {
            button.setVisibility(canSwitchNotify() ? View.GONE : View.VISIBLE);
            checkboxLayout.setVisibility(canSwitchNotify() ? View.VISIBLE : View.GONE);
            buttonContainerHeightDp = 60; //canSwitchNotify() ? 50 : 10 + 48 + 10;
            setVisibleHeight(visibleHeight);
        }
    }

    public Page getCurrentPage() {
        final View view = viewPager.getCurrentView();
        if (view == null) {
            return null;
        }
        return (Page) view;
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && viewPager != null && getCurrentPage() != null) {
            getCurrentPage().alignWithTabs();
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.starUserGiftsLoaded);
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.starUserGiftCollectionsLoaded);
        NotificationCenter.getInstance(currentAccount).addWeakObserver(this, NotificationCenter.updateInterfaces);
        final Page currentPage = getCurrentPage();
        if (currentPage != null) {
            currentPage.update(false);
        }
        fillTabs(false);
        updateTabsShown(false);
        if (list != null) {
            list.shown = true;
            list.load();
        }
        if (collections != null) {
            collections.shown = true;
            collections.load();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        discardReordering();
        super.onDetachedFromWindow();
        profilePreviewList = null;
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.starUserGiftsLoaded);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.starUserGiftCollectionsLoaded);
        NotificationCenter.getInstance(currentAccount).removeObserver(this, NotificationCenter.updateInterfaces);
        if (list != null) {
            list.shown = false;
        }
        if (collections != null) {
            collections.shown = false;
        }
    }

    public StarsController.GiftsList getCurrentList() {
        Page currentPage = getCurrentPage();
        if (currentPage != null) {
            return currentPage.list;
        }
        return list;
    }

    public int getGiftsCount() {
        final Page page = getCurrentPage();
        final StarsController.GiftsList selected = page == null ? list : page.list;
        if (selected != null) {
            if (selected.endReached) return selected.gifts.size();
            if (selected.hasFilters() && selected.gifts.isEmpty()) return 0;
            if (selected.totalCount > 0 && (!selected.gifts.isEmpty() || selected.lastOffset != null)) {
                return Math.max(selected.gifts.size(), selected.totalCount);
            }
        }
        if (page != null && page.isCollection) {
            if (selected == null) return 0;
            TLGen_StarGiftCollection collection = collections.findById(selected.collectionId);
            return Math.max(selected.gifts.size(), collection == null ? 0 : collection.gifts_count);
        }
        if (dialogId >= 0) {
            final TLGen_UserFull userFull = MessagesController.getInstance(currentAccount).getUserFull(dialogId);
            return userFull != null ? userFull.stargifts_count : 0;
        } else {
            final TLGen_ChatFull chatFull = MessagesController.getInstance(currentAccount).getChatFull(-dialogId);
            return chatFull != null ? chatFull.stargifts_count : 0;
        }
    }

    private final static HashMap<Pair<Integer, Long>, CharSequence> cachedLastEmojis = new HashMap<>();
    public CharSequence getLastEmojis(Paint.FontMetricsInt fontMetricsInt) {
        if (list == null) return "";
        final Pair<Integer, Long> key = new Pair<>(currentAccount, dialogId);
        if (list.gifts.isEmpty()) {
            if (list.loading) {
                final CharSequence cached = cachedLastEmojis.get(key);
                if (cached != null) {
                    return cached;
                }
            }
            return "";
        }

        final HashSet<Long> giftsIds = new HashSet<>();
        final ArrayList<TLRPC.Document> gifts = new ArrayList<>();
        for (int i = 0; gifts.size() < 3 && i < list.gifts.size(); ++i) {
            final TLGen_SavedStarGift gift = list.gifts.get(i);
            final TLRPC.Document doc = gift.gift.getDocument();
            if (doc == null) continue;
            if (giftsIds.contains(doc.id)) continue;
            giftsIds.add(doc.id);
            gifts.add(doc);
        }

        if (gifts.isEmpty()) return "";
        final SpannableStringBuilder ssb = new SpannableStringBuilder(" ");
        for (int i = 0; i < gifts.size(); ++i) {
            final TLRPC.Document sticker = gifts.get(i);
            final SpannableStringBuilder emoji = new SpannableStringBuilder(MessageObject.getEmoji(sticker));
            final AnimatedEmojiSpan span = new AnimatedEmojiSpan(sticker, .9f, fontMetricsInt);
            emoji.setSpan(span, 0, emoji.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ssb.append(emoji);
        }

        cachedLastEmojis.put(key, ssb);
        return ssb;
    }

    public long getLastEmojisHash() {
        if (list == null || list.gifts.isEmpty()) return 0;

        long hash = 0;
        int giftsCount = 0;
        final HashSet<Long> giftsIds = new HashSet<>();
        for (int i = 0; giftsCount < 3 && i < list.gifts.size(); ++i) {
            final TLGen_SavedStarGift gift = list.gifts.get(i);
            final TLRPC.Document doc = gift.gift.getDocument();
            if (doc == null) continue;
            if (!giftsIds.add(doc.id)) continue;
            hash = Objects.hash(hash, doc.id);
            giftsCount++;
        }

        return hash;
    }

    private int visibleHeight = AndroidUtilities.displaySize.y;
    public void setVisibleHeight(int height) {
        final boolean changed = visibleHeight != height;
        visibleHeight = height;
        if (changed && viewPager != null && getCurrentPage() != null) getCurrentPage().alignWithTabs();
        updateButton();
        if (viewPager != null) {
            for (View view : viewPager.getViewPages()) {
                if (view instanceof Page) {
                    ((Page) view).setVisibleHeight(visibleHeight);
                }
            }
        }
    }

    public RecyclerListView getCurrentListView() {
        final Page currentPage = getCurrentPage();
        if (currentPage != null) {
            return currentPage.listView;
        }
        return null;
    }

    public static class TextFactory extends UItem.UItemFactory<LinkSpanDrawable.LinksTextView> {
        static { setup(new TextFactory()); }

        @Override
        public LinkSpanDrawable.LinksTextView createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new LinkSpanDrawable.LinksTextView(context) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                    super.onMeasure(
                        MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                        heightMeasureSpec
                    );
                }
            };
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            final LinkSpanDrawable.LinksTextView textView = (LinkSpanDrawable.LinksTextView) view;
            textView.setGravity(item.intValue);
            if (item.object2 instanceof Integer) {
                ThemeBind.textColor(textView, (Integer) item.object2, item.object instanceof Theme.ResourcesProvider ? (Theme.ResourcesProvider) item.object : null);
            } else {
                ThemeBind.clear(textView);
            textView.setTextColor((int) item.longValue);
            }
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, item.floatValue);
            textView.setTypeface(item.accent ? AndroidUtilities.bold() : null);
            textView.setPadding(item.pad, 0, item.pad, item.iconResId);
            textView.setText(item.text);
        }

        public static UItem asBoldText(int color, int gravity, float textSizeDp, CharSequence text) {
            return asText(color, gravity, textSizeDp, text, true, 0, 0);
        }

        public static UItem asText(int color, int gravity, float textSizeDp, CharSequence text) {
            return asText(color, gravity, textSizeDp, text, false, 0, 0);
        }

        public static UItem asText(int color, int gravity, float textSizeDp, CharSequence text, boolean bold, int padding, int bottomPadding) {
            UItem item = UItem.ofFactory(TextFactory.class);
            item.text = text;
            item.intValue = gravity;
            item.longValue = color;
            item.floatValue = textSizeDp;
            item.pad = padding;
            item.iconResId = bottomPadding;
            item.accent = bold;
            return item;
        }
    }

    public void updateColors() {
//        setBackgroundColor(backgroundColor = Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider));
//        tabsView.setBackgroundColor(backgroundColor);
        button.updateColors();
        final int buttonColor = processColor(Theme.getColor(Theme.key_featuredStickers_addButton, resourcesProvider));
        if (button.getBackground() instanceof android.graphics.drawable.ShapeDrawable) {
            if (((android.graphics.drawable.ShapeDrawable) button.getBackground()).getPaint().getColor() != buttonColor) {
                Theme.setDrawableColor(button.getBackground(), buttonColor);
                button.invalidate();
            }
        } else {
            button.setBackground(Theme.createRoundRectDrawable(dp(19), buttonColor));
        }
        View[] pages = viewPager.getViewPages();
        if (pages != null) {
            for (int i = 0; i < pages.length; ++i) {
                if (pages[i] != null) {
                    ((Page) pages[i]).updateColors();
                }
            }
        }
        checkboxTextView.setTextColor(Theme.getColor(Theme.key_dialogTextBlack, resourcesProvider));
    }

    public static class UnpinSheet extends BottomSheet {
        long selectedGift = 0;
        public UnpinSheet(Context context, long dialogId, TLGen_SavedStarGift newPinned, Theme.ResourcesProvider resourcesProvider, Utilities.Callback0Return<BulletinFactory> whenDone) {
            super(context, false, resourcesProvider);
            fixNavigationBar();

            final LinearLayout layout = new LinearLayout(context);
            layout.setOrientation(LinearLayout.VERTICAL);

            final TextView titleView = TextHelper.makeTextView(context, 20, Theme.key_windowBackgroundWhiteBlackText, true, resourcesProvider);
            titleView.setText(getString(R.string.Gift2UnpinAlertTitle));
            layout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 12, 22, 0));

            final TextView subtitleView = TextHelper.makeTextView(context, 14, Theme.key_windowBackgroundWhiteGrayText, false, resourcesProvider);
            subtitleView.setText(getString(R.string.Gift2UnpinAlertSubtitle));
            layout.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 22, 4.33f, 22, 10));

            final ButtonWithCounterView button = new ButtonWithCounterView(context, resourcesProvider);

            final StarsController.GiftsList giftsList = StarsController.getInstance(currentAccount).getProfileGiftsList(dialogId);
            final UniversalRecyclerView listView = new UniversalRecyclerView(context, currentAccount, 0, (items, adapter) -> {
                for (TLGen_SavedStarGift g : giftsList.gifts) {
                    if (g.pinned_to_top) {
                        items.add(PeerColorActivity.GiftCell.Factory.asGiftCell(g).setChecked(selectedGift == g.gift.id).setSpanCount(1));
                    }
                }
            }, (item, view, position, x, y) -> {
                final long id = ((TLGen_SavedStarGift) item.object).gift.id;
                if (selectedGift == id) {
                    selectedGift = 0;
                } else {
                    selectedGift = id;
                }
                button.setEnabled(selectedGift != 0);
                if (view.getParent() instanceof ViewGroup) {
                    final ViewGroup p = (ViewGroup) view.getParent();
                    for (int i = 0; i < p.getChildCount(); ++i) {
                        final View child = p.getChildAt(i);
                        if (child instanceof PeerColorActivity.GiftCell) {
                            ((PeerColorActivity.GiftCell) child).setSelected(selectedGift == ((PeerColorActivity.GiftCell) child).getGiftId(), true);
                        }
                    }
                }
            }, null, resourcesProvider) {
                @Override
                public Integer getSelectorColor(int position) {
                    return 0;
                }
            };
            listView.setSpanCount(3);
            listView.setOverScrollMode(OVER_SCROLL_NEVER);
            listView.setScrollEnabled(false);
            layout.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 11, 0, 11, 0));

            button.setText(getString(R.string.Gift2UnpinAlertButton), false);
            layout.addView(button, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 48, 22, 9, 22, 9));
            button.setEnabled(false);
            button.setOnClickListener(v -> {
                final ArrayList<TLGen_SavedStarGift> pinned = giftsList.getPinned();
                int index = -1;
                TLGen_SavedStarGift replacing = null;
                for (int i = 0; i < pinned.size(); ++i) {
                    if (pinned.get(i).gift.id == selectedGift) {
                        index = i;
                        replacing = pinned.get(i);
                        break;
                    }
                }
                if (replacing == null) return;

                replacing.pinned_to_top = false;
                pinned.set(index, newPinned);
                newPinned.pinned_to_top = true;
                giftsList.setPinned(pinned);

                dismiss();
                whenDone.run().createSimpleBulletin(R.raw.ic_pin, formatString(R.string.Gift2ReplacedPinTitle, getGiftName(newPinned.gift)), formatString(R.string.Gift2ReplacedPinSubtitle, getGiftName(replacing.gift))).show();
            });

            setCustomView(layout);
        }
    }

    private void openEnterNameAlert(String editing, Utilities.Callback<String> whenDone) {
        if (currentMenu != null && currentMenu.actionBarPopupWindow != null) {
            currentMenu.actionBarPopupWindow.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        }
        AlertsCreator.createSimpleTextInputAlert(getContext(), fragment,
            getString(editing != null ? R.string.Gift2EditCollectionNameTitle : R.string.Gift2NewCollectionTitle),
            editing != null ? null : getString(R.string.Gift2NewCollectionText),
            getString(R.string.Gift2NewCollectionHint), editing, 12,
            getString(editing != null ? R.string.Edit : R.string.Create), resourcesProvider, whenDone::run);
    }

    public void createCollection() {
        openEnterNameAlert(null, name -> {
            collections.createCollection(name, collection -> {
                fillTabs(true);
                tabsView.scrollToTab(collection.collection_id, 1 + collections.indexOf(collection.collection_id));
                if (fragment instanceof ProfileActivity) {
                    ((ProfileActivity) fragment).scrollToSharedMedia(true);
                }
                updateTabsShown(true);
            });
        });
    }

    public void addGifts() {
        final Page currentPage = getCurrentPage();
        if (currentPage == null || currentPage.list == null || !currentPage.isCollection) return;
        final int collectionId = currentPage.list.collectionId;
        new SelectGiftsBottomSheet(fragment, dialogId, collectionId, gifts -> {
            collections.addGifts(collectionId, gifts, true);
            currentPage.update(true);
            fillTabs(true);
            updateTabsShown(true);

            final TLGen_StarGiftCollection collection = collections.findById(collectionId);
            if (collection != null) {
                if (gifts.size() > 1) {
                    final TLGen_SavedStarGift firstGift = gifts.get(0);
                    final Bulletin bulletin = BulletinFactory.of(fragment)
                        .createSimpleMultiBulletin(
                            firstGift.gift.getDocument(),
                            AndroidUtilities.replaceTags(formatPluralStringComma("Gift2AddedToCollectionMany", gifts.size(), collection.title))
                        );
                    bulletin.hideAfterBottomSheet = false;
                    bulletin.show();
                } else if (gifts.size() == 1) {
                    final TLGen_SavedStarGift gift = gifts.get(0);
                    final Bulletin bulletin = BulletinFactory.of(fragment)
                        .createSimpleMultiBulletin(
                            gift.gift.getDocument(),
                            AndroidUtilities.replaceTags(formatString(R.string.Gift2AddedToCollection, getGiftName(gift.gift), collection.title))
                        );
                    bulletin.hideAfterBottomSheet = false;
                    bulletin.show();
                }
            }
        }).show();
    }

    public static void setGiftFilterOptionsClickListeners(View view, StarsController.GiftsList list, Runnable update, int flag) {
        view.setOnClickListener(v -> {
            list.toggleTypeIncludeFlag(flag);
            update.run();
        });
        view.setOnLongClickListener(v -> {
            list.forceTypeIncludeFlag(flag, true);
            update.run();
            return true;
        });
    }

}
