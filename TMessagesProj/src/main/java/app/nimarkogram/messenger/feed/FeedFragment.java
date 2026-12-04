// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.List;
import java.util.function.BiPredicate;

import app.nimarkogram.messenger.utils.ui.RowPressFeedback;
import app.nimarkogram.messenger.notifications.InAppNotifications;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

abstract class FeedFragment extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {
    FeedLifetime lifetime;
    private long ownerSession;

    FeedFragment(int account) {
        setCurrentAccount(account);
    }

    @Override
    public boolean onFragmentCreate() {
        UserConfig config = getUserConfig();
        ownerSession = InAppNotifications.session(currentAccount);
        lifetime = new FeedLifetime(currentAccount, config.getClientUserId(), config.loginTime);
        if (!isOwner() || !super.onFragmentCreate()) {
            return false;
        }
        getNotificationCenter().addObserver(this, NotificationCenter.appDidLogout);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.activeAccountChanged);
        return true;
    }

    @Override
    public void onResume() {
        super.onResume();
        if (isOwner()) {
            lifetime.resume();
        } else {
            endSession();
        }
    }

    @Override
    public void onPause() {
        lifetime.pause();
        super.onPause();
    }

    @Override
    public void onFragmentDestroy() {
        lifetime.close();
        getNotificationCenter().removeObserver(this, NotificationCenter.appDidLogout);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.activeAccountChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if ((id == NotificationCenter.appDidLogout && account == currentAccount)
                || (id == NotificationCenter.activeAccountChanged && !isOwner())) {
            endSession();
        }
    }

    private void endSession() {
        lifetime.close();
        releaseInAppNotificationPanel();
        onSessionEnded();
        dismissCurrentDialog();
        if (fragmentView != null) {
            fragmentView.setVisibility(View.INVISIBLE);
        }
        AndroidUtilities.runOnUIThread(() -> {
            if (getParentLayout() != null && getParentLayout().getLastFragment() == this) {
                finishFragment(false);
            }
        });
    }

    void onSessionEnded() {}

    boolean isOwner() {
        UserConfig config = getUserConfig();
        return lifetime != null && ownerSession == InAppNotifications.session(currentAccount)
                && lifetime.owns(UserConfig.selectedAccount, config.getClientUserId(), config.loginTime);
    }

    boolean accepts(long ticket) {
        UserConfig config = getUserConfig();
        return lifetime != null && ownerSession == InAppNotifications.session(currentAccount)
                && lifetime.accepts(ticket, UserConfig.selectedAccount, config.getClientUserId(), config.loginTime);
    }

    boolean canInteract() {
        return accepts(lifetime.ticket());
    }

    @Override
    protected boolean overlaysInAppNotifications() { return true; }

    @Override
    public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        return lifetime != null && canInteract() ? super.getInAppNotificationPanel() : null;
    }

    @Override
    public ActionBar createActionBar(Context context) {
        Theme.ResourcesProvider resourcesProvider = getResourceProvider();
        ActionBar bar = new FeedActionBar(context, resourcesProvider);
        ThemeBind.backgroundColor(bar, Theme.key_actionBarDefault, resourcesProvider);
        ThemeBind.actionBarItemsBackgroundColor(bar, Theme.key_actionBarDefaultSelector, resourcesProvider, false);
        ThemeBind.actionBarItemsBackgroundColor(bar, Theme.key_actionBarActionModeDefaultSelector, resourcesProvider, true);
        ThemeBind.actionBarItemsColor(bar, Theme.key_actionBarDefaultIcon, resourcesProvider, false);
        ThemeBind.actionBarItemsColor(bar, Theme.key_actionBarActionModeDefaultIcon, resourcesProvider, true);
        if (isInPreviewMode() || isInBubbleMode() || getParentLayout() != null && getParentLayout().isLayersLayout()) {
            bar.setOccupyStatusBar(false);
        }
        return bar;
    }

    private static final class FeedActionBar extends ActionBar {
        private final TextView title;
        private CharSequence fullTitle;
        private CharSequence shortTitle;
        private int titleLeft;
        private int toolbarRowHeight;
        private boolean titleOnOwnRow;

        FeedActionBar(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context, resourcesProvider);
            title = new TextView(context) {
                @Override
                protected void onDraw(Canvas canvas) {
                    Layout layout = getLayout();
                    if (layout != null) {
                        int save = canvas.save();
                        canvas.translate(getCompoundPaddingLeft(), getTotalPaddingTop());
                        layout.getPaint().setColor(getCurrentTextColor());
                        layout.draw(canvas);
                        canvas.restoreToCount(save);
                    }
                }
            };
            title.setTypeface(AndroidUtilities.bold());
            title.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
            title.setPadding(dp(2), dp(4), dp(2), dp(4));
            if (Build.VERSION.SDK_INT >= 28) {
                title.setAccessibilityHeading(true);
            }
            ThemeBind.textColor(title, Theme.key_actionBarDefaultTitle, resourcesProvider);
            addView(title, 0, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
            setSearchProgressListener(this::updateTitleVisibility);
        }

        private void updateTitleVisibility() {
            float alpha = titleOnOwnRow ? 1f : 1f - searchFieldVisibleAlpha;
            title.setAlpha(alpha);
            title.setVisibility(alpha == 0f ? INVISIBLE : VISIBLE);
        }

        @Override
        public void setTitle(CharSequence value) {
            setTitleWithShortLabel(value, null);
        }

        private void setTitleWithShortLabel(CharSequence value, CharSequence shortTitle) {
            fullTitle = value;
            this.shortTitle = shortTitle;
            title.setText(value);
            title.setContentDescription(null);
        }

        @Override
        public String getTitle() {
            return fullTitle == null ? "" : fullTitle.toString();
        }

        @Override
        public ActionBarMenu createMenu() {
            if (menu == null) {
                menu = new ActionBarMenu(getContext(), this) {
                    @Override
                    public ActionBarMenuItem addItem(int id, int icon) {
                        return super.addItem(id, icon, getMenuResourcesProvider());
                    }
                };
                addView(menu, 0, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT,
                        Gravity.RIGHT));
            }
            return menu;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            boolean rtl = LocaleController.isRTL;
            int direction = rtl ? LAYOUT_DIRECTION_RTL : LAYOUT_DIRECTION_LTR;
            if (menu != null) {
                menu.setLayoutDirection(direction);
            }
            title.setLayoutDirection(direction);
            boolean center = shouldCenterTitle();
            title.setTextAlignment(center ? TEXT_ALIGNMENT_CENTER : TEXT_ALIGNMENT_VIEW_START);
            Configuration configuration = getResources().getConfiguration();
            int textSizeSp = !AndroidUtilities.isTablet()
                    && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ? 18 : 20;
            float textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, textSizeSp,
                    getResources().getDisplayMetrics());
            if (title.getTextSize() != textSize) {
                title.setTextSize(TypedValue.COMPLEX_UNIT_PX, textSize);
            }

            super.onMeasure(widthSpec, heightSpec);
            ImageView back = getBackButton();
            int width = getMeasuredWidth();
            int backWidth = back != null && back.getVisibility() != GONE ? back.getMeasuredWidth() : 0;
            int actionsWidth = titleMenuWidth();
            int left = (rtl ? actionsWidth : backWidth) + dp(8);
            int right = width - (rtl ? backWidth : actionsWidth) - dp(8);
            if (!TextUtils.isEmpty(shortTitle)) {
                int textWidth = right - left - title.getCompoundPaddingLeft() - title.getCompoundPaddingRight();
                boolean useShortTitle = Layout.getDesiredWidth(fullTitle, title.getPaint()) > textWidth
                        && Layout.getDesiredWidth(shortTitle, title.getPaint()) <= textWidth;
                CharSequence displayedTitle = useShortTitle ? shortTitle : fullTitle;
                if (!TextUtils.equals(title.getText(), displayedTitle)) {
                    title.setText(displayedTitle);
                    title.setContentDescription(useShortTitle ? fullTitle : null);
                }
            }
            int unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
            title.measure(unspecified, unspecified);
            int nativeRowHeight = getCurrentActionBarHeight();
            toolbarRowHeight = nativeRowHeight;
            titleOnOwnRow = title.getMeasuredWidth() > right - left;
            if (titleOnOwnRow) {
                left = Math.min(dp(16), width / 2);
                right = width - left;
                title.measure(MeasureSpec.makeMeasureSpec(right - left, MeasureSpec.AT_MOST), unspecified);
                setMeasuredDimension(width, getMeasuredHeight() + title.getMeasuredHeight());
            } else if (title.getMeasuredHeight() > nativeRowHeight) {
                toolbarRowHeight = title.getMeasuredHeight();
                setMeasuredDimension(width, getMeasuredHeight() + toolbarRowHeight - nativeRowHeight);
            }
            int lastLeft = right - title.getMeasuredWidth();
            titleLeft = center ? Math.max(left, Math.min(lastLeft, (width - title.getMeasuredWidth()) / 2))
                    : rtl ? lastLeft : left;
            updateTitleVisibility();
        }

        private int titleMenuWidth() {
            if (menu == null || menu.getVisibility() == GONE) {
                return 0;
            }
            if (!isSearchFieldVisible() && !menu.searchFieldVisible()) {
                return menu.getMeasuredWidth();
            }
            int width = menu.getPaddingLeft() + menu.getPaddingRight();
            for (int i = 0; i < menu.getChildCount(); i++) {
                if (menu.getChildAt(i) instanceof ActionBarMenuItem item) {
                    LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) item.getLayoutParams();
                    width += params.width + params.leftMargin + params.rightMargin;
                }
            }
            return width;
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            boolean rtl = LocaleController.isRTL;
            int actionOffsetY = (toolbarRowHeight - getCurrentActionBarHeight()) / 2;
            ImageView back = getBackButton();
            if (back != null) {
                back.offsetTopAndBottom(actionOffsetY);
                back.setScaleX(rtl ? -1 : 1);
                if (rtl) {
                    back.offsetLeftAndRight(getWidth() - back.getRight() - back.getLeft());
                }
            }
            if (menu != null && menu.getVisibility() != GONE) {
                menu.offsetTopAndBottom(actionOffsetY);
                if (rtl) {
                    menu.offsetLeftAndRight(getWidth() - menu.getRight() - menu.getLeft());
                    if (!isSearchFieldVisible() && menu.searchFieldVisible()) {
                        menu.translateXItems(menu.getVisibleItemsLayoutWidth());
                    }
                }
                for (int i = 0; i < menu.getChildCount(); i++) {
                    if (menu.getChildAt(i) instanceof ActionBarMenuItem item && item.hasSubMenu()) {
                        item.setSubMenuOpenSide(rtl ? 1 : 0);
                    }
                }
            }
            int titleTop = getOccupyStatusBar() ? AndroidUtilities.statusBarHeight : 0;
            titleTop += titleOnOwnRow ? toolbarRowHeight : (toolbarRowHeight - title.getMeasuredHeight()) / 2;
            title.layout(titleLeft, titleTop, titleLeft + title.getMeasuredWidth(), titleTop + title.getMeasuredHeight());
        }
    }

    void setupActionBar(int title) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        String fullTitle = getString(title);
        if (title == R.string.NM_Feed_EditCategory && actionBar instanceof FeedActionBar bar) {
            bar.setTitleWithShortLabel(fullTitle, getString(R.string.NM_Feed_EditCategoryShort));
        } else {
            actionBar.setTitle(fullTitle);
        }
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (!canInteract()) {
                    return;
                }
                if (id == -1) {
                    onToolbarBack();
                } else {
                    onAction(id);
                }
            }
        });
    }

    void onToolbarBack() {
        finishFragment();
    }

    void onAction(int id) {}

    LinearLayout newColumn(Context context) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
        column.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        return column;
    }

    TextView label(Context context, int size, int colorKey) {
        TextView label = new TextView(context);
        label.setTextSize(size);
        label.setTextColor(getThemedColor(colorKey));
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setTextDirection(View.TEXT_DIRECTION_FIRST_STRONG);
        return label;
    }

    void styleControl(TextView view) {
        configureControl(view);
        view.setBackground(Theme.createSimpleSelectorRoundRectDrawable(0,
                getThemedColor(Theme.key_windowBackgroundWhite), getThemedColor(Theme.key_listSelector)));
    }

    void styleControl(TextView view, int radiusDp, int colorKey) {
        configureControl(view);
        styleRow(view, radiusDp, colorKey);
    }

    void styleRow(View view, int radiusDp, int colorKey) {
        view.setBackground(Theme.createRoundRectDrawable(dp(radiusDp), getThemedColor(colorKey)));
        RowPressFeedback.apply(view, getResourceProvider(), radiusDp);
    }

    private void configureControl(TextView view) {
        view.setMinHeight(AndroidUtilities.dp(48));
        view.setPaddingRelative(AndroidUtilities.dp(16), AndroidUtilities.dp(9),
                AndroidUtilities.dp(16), AndroidUtilities.dp(9));
        view.setFocusable(true);
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override
            public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (host.isClickable()) {
                    info.setClassName(android.widget.Button.class.getName());
                }
            }
        });
    }

    ImageView icon(Context context, int drawable, int colorKey) {
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(iconDrawable(context, drawable, colorKey));
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        return icon;
    }

    Drawable iconDrawable(Context context, int drawable, int colorKey) {
        Drawable icon = context.getResources().getDrawable(drawable).mutate();
        icon.setColorFilter(new PorterDuffColorFilter(getThemedColor(colorKey), PorterDuff.Mode.SRC_IN));
        return icon;
    }

    RecyclerListView newList(Context context) {
        RecyclerListView list = new RecyclerListView(context, getResourceProvider());
        configureList(list);
        return list;
    }

    void configureList(RecyclerListView list) {
        list.setLayoutManager(new LinearLayoutManager(list.getContext()));
        list.setItemAnimator(null);
        list.setAccessibilityEnabled(false);
    }

    FrameLayout addListViewport(LinearLayout root, RecyclerListView list) {
        FrameLayout viewport = new FrameLayout(root.getContext());
        root.addView(viewport, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        viewport.addView(list, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        return viewport;
    }

    TextView addEmptyLabel(LinearLayout root, int minHeight) {
        TextView empty = label(root.getContext(), 16, Theme.key_windowBackgroundWhiteGrayText2);
        empty.setGravity(Gravity.CENTER);
        empty.setMinHeight(minHeight);
        empty.setPaddingRelative(dp(24), dp(8), dp(24), dp(8));
        empty.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        root.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return empty;
    }

    final class StatusStrip extends FrameLayout {
        private final boolean wrapActions;
        private View active;

        StatusStrip(Context context) {
            this(context, false);
        }

        StatusStrip(Context context, boolean wrapActions) {
            super(context);
            this.wrapActions = wrapActions;
            setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        }

        void addState(int message, int action, Runnable click) {
            addState(message == 0 ? action : message, message, action, click);
        }

        void addState(int state, int message, int action, Runnable click) {
            LinearLayout row = new LinearLayout(getContext());
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(dp(48));
            TextView caption = label(getContext(), 14, Theme.key_windowBackgroundWhiteGrayText2);
            caption.setText(message == 0 ? null : getString(message));
            caption.setPaddingRelative(dp(16), dp(6), dp(8), dp(6));
            caption.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
            row.addView(caption, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT,
                    wrapActions && message == 0 ? 0 : 3));
            if (action != 0) {
                TextView button = label(getContext(), 14, Theme.key_windowBackgroundWhiteBlueText);
                styleControl(button);
                button.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector),
                        Theme.RIPPLE_MASK_ALL));
                button.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                button.setText(getString(action));
                button.setOnClickListener(v -> {
                    if (active == row && canInteract()) {
                        click.run();
                    }
                });
                row.addView(button, new LinearLayout.LayoutParams(0,
                        wrapActions ? ViewGroup.LayoutParams.WRAP_CONTENT : ViewGroup.LayoutParams.MATCH_PARENT, 2));
            }
            row.setId(state);
            row.setVisibility(INVISIBLE);
            addView(row, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }

        void show(int state) {
            View next = state == 0 ? null : findViewById(state);
            if (active != next) {
                if (active != null) {
                    active.setVisibility(INVISIBLE);
                }
                active = next;
                if (active != null) {
                    active.setVisibility(VISIBLE);
                }
            }
        }

        void show(int state, int emptyMessage, TextView empty) {
            show(state);
            TextView caption = active == null ? null : (TextView) ((LinearLayout) active).getChildAt(0);
            if (caption != null) {
                caption.setVisibility(emptyMessage != 0 ? INVISIBLE : VISIBLE);
            }
            CharSequence hint = emptyMessage == 0 ? "" : getString(emptyMessage);
            if (!TextUtils.equals(empty.getText(), hint)) {
                empty.setText(hint);
            }
            empty.setVisibility(emptyMessage == 0 ? GONE : VISIBLE);
        }
    }

    static <T> DiffUtil.DiffResult diffRows(List<T> oldRows, List<T> newRows,
                                          BiPredicate<T, T> sameItem, BiPredicate<T, T> sameContent) {
        return DiffUtil.calculateDiff(new DiffUtil.Callback() {
            @Override
            public int getOldListSize() {
                return oldRows.size();
            }

            @Override
            public int getNewListSize() {
                return newRows.size();
            }

            @Override
            public boolean areItemsTheSame(int oldPosition, int newPosition) {
                return sameItem.test(oldRows.get(oldPosition), newRows.get(newPosition));
            }

            @Override
            public boolean areContentsTheSame(int oldPosition, int newPosition) {
                return sameContent.test(oldRows.get(oldPosition), newRows.get(newPosition));
            }
        });
    }

    static final class ScrollAnchor {
        final Object key;
        final int offset;

        ScrollAnchor(Object key, int offset) {
            this.key = key;
            this.offset = offset;
        }

        static ScrollAnchor capture(RecyclerView list, List<?> survivors) {
            for (int i = 0; i < list.getChildCount(); i++) {
                View child = list.getChildAt(i);
                Object key = child.getTag();
                if (key != null && child.getBottom() > list.getPaddingTop() && survivors.contains(key)) {
                    int top = list.getLayoutManager().getDecoratedTop(child);
                    return new ScrollAnchor(key, top - list.getPaddingTop());
                }
            }
            return null;
        }

        void restore(RecyclerView list, List<?> keys) {
            int position = keys.indexOf(key);
            if (position >= 0) {
                ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(position, offset);
            }
        }
    }

    void showMessage(int message) {
        if (getParentActivity() != null && canInteract()) {
            showDialog(new org.telegram.ui.ActionBar.AlertDialog.Builder(getParentActivity(), getResourceProvider())
                    .setMessage(LocaleController.getString(message))
                    .setPositiveButton(LocaleController.getString(R.string.OK), null).create());
        }
    }
}
