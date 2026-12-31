/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import androidx.core.graphics.ColorUtils;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import android.view.View;
import android.view.ViewGroup;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.CubicBezierInterpolator;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.nimarkogram.messenger.ui.MessageMenuTweaks;
import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import app.nimarkogram.messenger.preferences.components.MessageMenuPreview;
import app.nimarkogram.messenger.preferences.components.PreviewLayout;
import app.nimarkogram.messenger.AppConfig;

public class MessageMenuOrderPreferencesActivity extends BaseFragment {

    private static final int MENU_RESET = 1;
    private static final IconBackgroundColors[] ROW_COLORS = {
            IconBackgroundColors.BLUE, IconBackgroundColors.PURPLE,
            IconBackgroundColors.GREEN, IconBackgroundColors.ORANGE,
            IconBackgroundColors.CYAN
    };

    private final Map<Integer, Integer> labels = labelByOption();
    private final Map<Integer, Integer> icons = iconByOption();
    private PreviewLayout previewLayout;
    private boolean moving;
    private RecyclerListView listView;
    private ListAdapter adapter;
    private MessageMenuPreview preview;
    private boolean dirty;
    private boolean pendingUpdate;
    private final ArrayList<Integer> workingOrder = new ArrayList<>();
    private int focusOption = ChatActivity.OPTION_REPLY;
    private final Runnable rebindPositions = () -> {
        if (listView == null || adapter == null || listView.getAdapter() != adapter) return;
        if (moving) return;
        int off = 0;
        for (int i = 0; i < listView.getChildCount(); ++i) {
            View view = listView.getChildAt(i);
            if (!(view instanceof MenuOrderCell cell)) continue;
            RecyclerView.ViewHolder holder = listView.getChildViewHolder(view);
            int position = holder.getAdapterPosition();
            if (position >= 0 && position < workingOrder.size()) {
                if (workingOrder.get(position) == focusOption && !isPaused()) {
                    off = view.getTop() < listView.getPaddingTop() ? view.getTop() - listView.getPaddingTop()
                            : Math.max(0, view.getBottom() - listView.getHeight() + listView.getPaddingBottom());
                }
                adapter.bindPosition(holder, cell, position, MessageMenuTweaks.isEnabled(workingOrder.get(position)));
            }
        }
        if (off != 0 && !listView.isComputingLayout()) {
            if (MessageMenuTelegramPlus.shouldAnimate()) listView.smoothScrollBy(0, off);
            else listView.scrollBy(0, off);
        }
    };
    private final Runnable previewFrame = () -> {
        pendingUpdate = false;
        updatePreview(true);
    };

    private void updatePreview(boolean animated) {
        if (preview == null) return;
        MessageMenuPreview.Actions sample = new MessageMenuPreview.Actions();
        boolean media = MessageMenuTweaks.isEnabled(focusOption) && isMediaAction(focusOption);
        for (int option : workingOrder) {
            if (!MessageMenuTweaks.isEnabled(option)) continue;
            if (!media && isMediaAction(option)) continue;
            if (option == ChatActivity.OPTION_TRANSLATE && focusOption != option) continue;
            Integer label = labels.get(option);
            Integer icon = icons.get(option);
            if (label != null && icon != null) sample.add(option, label, icon);
        }
        preview.showActions(sample, focusOption, animated, matchesCatalogue(workingOrder) ? null : workingOrder);
    }

    private static boolean isMediaAction(int option) {
        return option == ChatActivity.OPTION_SAVE_TO_GALLERY
                || option == ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC
                || option == ChatActivity.OPTION_SHARE;
    }

    private boolean moveItem(int from, int to, boolean immediate) {
        if (from < 0 || to < 0 || from == to || from >= workingOrder.size() || to >= workingOrder.size()) return false;
        View destination = listView.getLayoutManager().findViewByPosition(to);
        boolean outside = destination == null || destination.getTop() < listView.getPaddingTop()
                || destination.getBottom() > listView.getHeight() - listView.getPaddingBottom();
        LinearLayoutManager manager = (LinearLayoutManager) listView.getLayoutManager();
        int anchor = manager.findFirstVisibleItemPosition();
        View first = manager.findViewByPosition(anchor);
        int offset = first == null ? 0 : manager.getDecoratedTop(first) - listView.getPaddingTop();
        focusOption = workingOrder.remove(from);
        workingOrder.add(to, focusOption);
        dirty = true;
        adapter.notifyItemMoved(from, to);
        if (!outside && first != null && (immediate || from == anchor || to == anchor)) {
            manager.scrollToPositionWithOffset(anchor, offset);
        }
        if (!pendingUpdate) {
            pendingUpdate = true;
            listView.postOnAnimation(previewFrame);
        }
        if (immediate) {
            flush();
            if (outside) {
                listView.scrollToPosition(to);
            }
            adapter.notifyItemRangeChanged(Math.min(from, to), Math.abs(from - to) + 1);
            listView.announceForAccessibility(getString(labels.get(focusOption)) + " " + (to + 1) + " / " + workingOrder.size());
        }
        return true;
    }

    private ItemTouchHelper itemTouchHelper;


    private static final List<Integer> CATALOGUE = MessageMenuTweaks.DEFAULT_ORDER;

    private static Map<Integer, Integer> labelByOption() {
        Map<Integer, Integer> m = new HashMap<>();
        m.put(ChatActivity.OPTION_REPLY, R.string.Reply);
        m.put(ChatActivity.OPTION_COPY, R.string.Copy);
        m.put(ChatActivity.OPTION_FORWARD, R.string.Forward);
        m.put(ChatActivity.OPTION_EDIT, R.string.Edit);
        m.put(ChatActivity.OPTION_PIN, R.string.PinMessage);
        m.put(ChatActivity.OPTION_SAVE_TO_GALLERY, R.string.SaveToGallery);
        m.put(ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC, R.string.SaveToDownloads);
        m.put(ChatActivity.OPTION_SHARE, R.string.ShareFile);
        m.put(ChatActivity.OPTION_TRANSLATE, R.string.TranslateMessage);
        m.put(ChatActivity.OPTION_DELETE, R.string.Delete);
        return m;
    }

    private static Map<Integer, Integer> iconByOption() {
        Map<Integer, Integer> m = new HashMap<>();
        m.put(ChatActivity.OPTION_REPLY, R.drawable.menu_reply);
        m.put(ChatActivity.OPTION_COPY, R.drawable.msg_copy);
        m.put(ChatActivity.OPTION_FORWARD, R.drawable.msg_forward);
        m.put(ChatActivity.OPTION_EDIT, R.drawable.msg_edit);
        m.put(ChatActivity.OPTION_PIN, R.drawable.msg_pin);
        m.put(ChatActivity.OPTION_SAVE_TO_GALLERY, R.drawable.msg_photos_solar);
        m.put(ChatActivity.OPTION_SAVE_TO_DOWNLOADS_OR_MUSIC, R.drawable.msg_download);
        m.put(ChatActivity.OPTION_SHARE, R.drawable.msg_shareout);
        m.put(ChatActivity.OPTION_TRANSLATE, R.drawable.msg_translate);
        m.put(ChatActivity.OPTION_DELETE, R.drawable.msg_delete);
        return m;
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        buildWorkingOrder();
        return true;
    }

    private void buildWorkingOrder() {
        workingOrder.clear();
        List<Integer> persisted = AppConfig.messageMenuOrder;
        Set<Integer> seen = new HashSet<>();
        if (persisted != null) {
            for (Integer stored : persisted) {
                Integer opt = MessageMenuTweaks.normalizeOption(stored);
                if (opt != null && CATALOGUE.contains(opt) && seen.add(opt)) {
                    workingOrder.add(opt);
                }
            }
        }
        for (int opt : CATALOGUE) {
            if (seen.add(opt)) workingOrder.add(opt);
        }
    }

    @Override
    public View createView(Context context) {
        releaseList();
        actionBar.setBackButtonDrawable(new BackDrawable(false));
        actionBar.setTitle(getString(R.string.NM_PV_OrderTitle));
        actionBar.setAllowOverlayTitle(false);
        actionBar.setOccupyStatusBar(!AndroidUtilities.isTablet());

        ActionBarMenu menu = actionBar.createMenu();
        ActionBarMenuItem reset = menu.addItem(MENU_RESET, R.drawable.msg_reset);
        reset.setContentDescription(getString(R.string.NM_Menu_Reorder_Reset));

        final ActionBar owner = actionBar;
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (isFinished || actionBar != owner) return;
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_RESET) {
                    cancelMove();
                    listView.removeCallbacks(previewFrame);
                    pendingUpdate = false;
                    focusOption = ChatActivity.OPTION_REPLY;
                    dirty = false;
                    AppConfig.resetMessageMenuOrder();
                    for (int to = 0; to < CATALOGUE.size(); ++to) {
                        int from = workingOrder.indexOf(CATALOGUE.get(to));
                        if (from != to && from >= 0) {
                            workingOrder.add(to, workingOrder.remove(from));
                            adapter.notifyItemMoved(from, to);
                        }
                    }
                    adapter.notifyItemRangeChanged(0, workingOrder.size());
                    updatePreview(true);
                }
            }
        });

        fragmentView = new FrameLayout(context);
        fragmentView.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        FrameLayout frameLayout = (FrameLayout) fragmentView;

        listView = new RecyclerListView(context);
        listView.setAccessibilityEnabled(false);
        listView.setDrawSelection(false);
        listView.setVerticalScrollBarEnabled(false);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false) {
            @Override protected void calculateExtraLayoutSpace(@NonNull RecyclerView.State state, @NonNull int[] space) {
                super.calculateExtraLayoutSpace(state, space);
                int reserve = AndroidUtilities.dp(112);
                space[0] = Math.max(space[0], reserve);
                space[1] = Math.max(space[1], reserve);
            }
        });
        adapter = new ListAdapter(context);
        listView.setAdapter(adapter);
        if (!MessageMenuTelegramPlus.shouldAnimate()) {
            listView.setItemAnimator(null);
        } else if (listView.getItemAnimator() != null) {
            ((DefaultItemAnimator) listView.getItemAnimator()).setDelayAnimations(false);
            ((DefaultItemAnimator) listView.getItemAnimator()).setSupportsChangeAnimations(false);
        }
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        TextInfoPrivacyCell hint = new TextInfoPrivacyCell(context);
        hint.setText(getString(AppConfig.msgMenuItemsCompactView
                ? R.string.NM_PV_QuickOrder : R.string.NM_PV_OrderDrag));
        content.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        content.addView(listView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f));
        frameLayout.addView(content, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        preview = new MessageMenuPreview(context, this, true);
        previewLayout = PreviewLayout.attach(frameLayout, content, preview);
        updatePreview(false);
        listView.setSections(false);
        listView.setPinnedSectionViewport();
        actionBar.setAdaptiveBackground(listView);
        ViewCompat.setOnApplyWindowInsetsListener(frameLayout, this::onInsetsInternal);
        ViewCompat.requestApplyInsets(frameLayout);

        itemTouchHelper = new ItemTouchHelper(new TouchHelperCallback());
        itemTouchHelper.attachToRecyclerView(listView);

        return fragmentView;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (listView != null) {
            listView.setPadding(listView.getPaddingLeft(), listView.getPaddingTop(),
                    listView.getPaddingRight(), bottom);
            listView.setClipToPadding(false);
        }
    }

    private void cancelMove() {
        if (moving && listView != null) {
            long now = android.os.SystemClock.uptimeMillis();
            MotionEvent event = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try {
                listView.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
    }

    @Override public void onPause() {
        cancelMove();
        flush();
        super.onPause();
    }

    private void releaseList() {
        if (listView != null) {
            cancelMove();
            listView.setAdapter(null);
            if (itemTouchHelper != null) itemTouchHelper.attachToRecyclerView(null);
            listView.removeCallbacks(previewFrame);
            listView.removeCallbacks(rebindPositions);
        }
        pendingUpdate = false;
        previewLayout = null;
        moving = false;
        preview = null;
        listView = null;
        adapter = null;
        itemTouchHelper = null;
        flush();
    }

    @Override
    public void clearViews() {
        releaseList();
        super.clearViews();
    }

    @Override
    public void onFragmentDestroy() {
        releaseList();
        super.onFragmentDestroy();
    }

    private void flush() {
        if (!dirty) return;
        dirty = false;
        if (matchesCatalogue(workingOrder)) {
            AppConfig.resetMessageMenuOrder();
        } else {
            AppConfig.setMessageMenuOrder(new ArrayList<>(workingOrder));
        }
    }

    private static boolean matchesCatalogue(List<Integer> order) {
        return CATALOGUE.equals(order);
    }

    private class TouchHelperCallback extends ItemTouchHelper.Callback {
        private MenuOrderCell draggedCell;
        @Override
        public boolean isLongPressDragEnabled() { return true; }

        @Override
        public int getMovementFlags(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
            return makeMovementFlags(ItemTouchHelper.UP | ItemTouchHelper.DOWN, 0);
        }

        @Override
        public boolean onMove(@NonNull RecyclerView rv,
                              @NonNull RecyclerView.ViewHolder source,
                              @NonNull RecyclerView.ViewHolder target) {
            int from = source.getAdapterPosition();
            int to = target.getAdapterPosition();
            return moveItem(from, to, false);
        }

        @Override
        public void onMoved(@NonNull RecyclerView view, @NonNull RecyclerView.ViewHolder source, int from,
                            @NonNull RecyclerView.ViewHolder dest, int to, int x, int y) {
            if (dest.itemView.getTop() < view.getPaddingTop()
                    || dest.itemView.getBottom() > view.getHeight() - view.getPaddingBottom()) {
                super.onMoved(view, source, from, dest, to, x, y);
            }
        }

        @Override public void onChildDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent,
                                            @NonNull RecyclerView.ViewHolder holder, float dx, float dy,
                                            int state, boolean active) {
            if (state == ItemTouchHelper.ACTION_STATE_DRAG) {
                View row = holder.itemView;
                float min = parent.getPaddingTop() - row.getTop();
                float max = parent.getHeight() - parent.getPaddingBottom() - row.getBottom();
                dy = Math.min(max, Math.max(min, dy));
            }
            super.onChildDraw(canvas, parent, holder, dx, dy, state, active);
        }

        @Override
        public void onSelectedChanged(RecyclerView.ViewHolder vh, int actionState) {
            super.onSelectedChanged(vh, actionState);
            MenuOrderCell next = actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null
                    ? (MenuOrderCell) vh.itemView : null;
            moving = next != null;
            if (previewLayout != null) previewLayout.setOrderDragging(moving);
            if (actionState == ItemTouchHelper.ACTION_STATE_IDLE) {
                flush();
                if (draggedCell != null && draggedCell.isAttachedToWindow()) {
                    listView.removeCallbacks(rebindPositions);
                    listView.postOnAnimation(rebindPositions);
                }
            }
            if (draggedCell != null && draggedCell != next) {
                draggedCell.setDragging(false, true);
            }
            draggedCell = next;
            listView.cancelClickRunnables(true);
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && vh != null) {
                ((MenuOrderCell) vh.itemView).setDragging(true, true);
            }
        }

        @Override
        public void clearView(@NonNull RecyclerView rv, @NonNull RecyclerView.ViewHolder vh) {
            if (rv == null || rv != listView) return;
            super.clearView(rv, vh);
            ((MenuOrderCell) vh.itemView).setDragging(false, true);
            if (draggedCell == vh.itemView) draggedCell = null;
            listView.cancelClickRunnables(true);
            flush();
            if (rv.isAttachedToWindow()) {
                rv.removeCallbacks(rebindPositions);
                rv.postOnAnimation(rebindPositions);
                if (vh.itemView.isAttachedToWindow()) {
                    vh.itemView.announceForAccessibility(vh.itemView.getContentDescription());
                }
            }
        }
        @Override
        public void onSwiped(@NonNull RecyclerView.ViewHolder vh, int direction) {}
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {
        private final Context ctx;

        ListAdapter(Context context) { this.ctx = context; setHasStableIds(true); }
        @Override
        public long getItemId(int position) { return workingOrder.get(position); }

        @Override
        public int getItemCount() { return workingOrder.size(); }

        @Override
        public boolean isEnabled(@NonNull RecyclerView.ViewHolder holder) { return true; }
        @Override
        public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
            holder.itemView.setPressed(false);
            ((MenuOrderCell) holder.itemView).setDragging(false, false);
            super.onViewRecycled(holder);
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            MenuOrderCell cell = new MenuOrderCell(ctx);
            cell.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            RecyclerListView.Holder holder = new RecyclerListView.Holder(cell);
            cell.setFocusable(true);
            cell.setOnKeyListener((v, key, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN || !event.isAltPressed()
                        || key != KeyEvent.KEYCODE_DPAD_UP && key != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                int from = holder.getAdapterPosition();
                return moveItem(from, from + (key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1), true);
            });
            cell.handle.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && holder.getAdapterPosition() != RecyclerView.NO_POSITION) {
                    itemTouchHelper.startDrag(holder);
                }
                return false;
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            MenuOrderCell cell = (MenuOrderCell) holder.itemView;
            int opt = workingOrder.get(position);
            Integer labelRes = labels.get(opt);
            Integer iconRes = icons.get(opt);
            String text = labelRes != null ? LocaleController.getString(labelRes) : ("#" + opt);
            int icon = iconRes != null ? iconRes : R.drawable.msg_reorder;
            int catalogueIndex = Math.max(0, CATALOGUE.indexOf(opt));
            IconBackgroundColors color = ROW_COLORS[catalogueIndex % ROW_COLORS.length];
            cell.content.set(color.top, color.bottom, icon, text, null, null, false);
            boolean enabled = MessageMenuTweaks.isEnabled(opt);
            cell.content.setAlpha(enabled ? 1f : .58f);
            cell.setContentDescription(text);
            bindPosition(holder, cell, position, enabled);
        }

        private void bindPosition(RecyclerView.ViewHolder holder, MenuOrderCell cell, int position, boolean enabled) {
            for (int delta : new int[]{-1, 1}) {
                AccessibilityNodeInfoCompat.AccessibilityActionCompat action = delta < 0
                        ? AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_UP
                        : AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SCROLL_DOWN;
                if (position + delta < 0 || position + delta >= workingOrder.size()) {
                    ViewCompat.removeAccessibilityAction(cell, action.getId());
                } else {
                    ViewCompat.replaceAccessibilityAction(cell, action,
                            getString(delta < 0 ? R.string.NM_BT_MoveUp : R.string.NM_BT_MoveDown), (view, arguments) -> {
                        int from = holder.getAdapterPosition();
                        return moveItem(from, from + delta, true);
                    });
                }
            }
            String state = (position + 1) + " / " + workingOrder.size();
            if (!enabled) state = getString(R.string.PopupDisabled) + ", " + state;
            ViewCompat.setStateDescription(cell, state);
        }
    }
    private static class MenuOrderCell extends FrameLayout {
        final SettingsActivity.SettingCell content;
        final ImageView handle;
        private final Paint dragPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float dragHighlight;
        private boolean dragging;
        private ValueAnimator dragAnimator;
        void setDragging(boolean value, boolean animated) {
            if (dragging == value && animated) return;
            dragging = value;
            if (dragAnimator != null) {
                dragAnimator.cancel();
                dragAnimator = null;
            }
            final float target = value ? 1f : 0f;
            if (!animated || !isAttachedToWindow() || !MessageMenuTelegramPlus.shouldAnimate()) {
                dragHighlight = target;
                invalidate();
                return;
            }
            dragAnimator = ValueAnimator.ofFloat(dragHighlight, target);
            dragAnimator.setDuration(180);
            dragAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            dragAnimator.addUpdateListener(animation -> {
                dragHighlight = (float) animation.getAnimatedValue();
                invalidate();
            });
            dragAnimator.start();
        }
        @Override
        protected void dispatchDraw(Canvas canvas) {
            if (dragging || dragHighlight > 0f) {
                dragPaint.setColor(ColorUtils.blendARGB(
                        Theme.getColor(Theme.key_windowBackgroundWhite),
                        Theme.getColor(Theme.key_windowBackgroundWhiteBlueText), 0.12f * dragHighlight));
                dragPaint.setAlpha(255);
                canvas.drawRoundRect(0, 0, getWidth(), getHeight(),
                        AndroidUtilities.dp(12), AndroidUtilities.dp(12), dragPaint);
            }
            super.dispatchDraw(canvas);
        }
        @Override
        protected void onDetachedFromWindow() {
            setPressed(false);
            setDragging(false, false);
            super.onDetachedFromWindow();
        }
        @Override public boolean performHapticFeedback(int feedbackConstant, int flags) {
            return !AppConfig.disableVibration && super.performHapticFeedback(feedbackConstant,
                    flags & ~HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
        }

        MenuOrderCell(Context context) {
            super(context);
            content = new SettingsActivity.SettingCell(context, null);
            content.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            addView(content, LayoutHelper.createFrame(-1, -2, android.view.Gravity.CENTER_VERTICAL,
                    LocaleController.isRTL ? 48 : 0, 0, LocaleController.isRTL ? 0 : 48, 0));
            handle = new ImageView(context);
            handle.setImageResource(R.drawable.msg_reorder);
            org.telegram.ui.ActionBar.ThemeBind.colorFilter(handle, Theme.key_windowBackgroundWhiteGrayIcon, android.graphics.PorterDuff.Mode.SRC_IN);
            handle.setScaleType(ImageView.ScaleType.CENTER);
            handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(handle, LayoutHelper.createFrame(48, -1,
                    (LocaleController.isRTL ? android.view.Gravity.LEFT : android.view.Gravity.RIGHT) | android.view.Gravity.CENTER_VERTICAL));
        }
    }
}
