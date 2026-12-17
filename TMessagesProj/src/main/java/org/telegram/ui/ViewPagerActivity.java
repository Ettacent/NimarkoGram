/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dpf2;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Path;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.SimpleActionBar;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ViewPagerFixed;

import java.util.ArrayList;
import java.util.HashSet;

public abstract class ViewPagerActivity extends BaseFragment {
    protected final SparseArray<FragmentState> fragmentsArr = new SparseArray<>();

    protected FrameLayout contentView;
    protected ViewPagerActivityPagerLayout viewPager;
    private int initialFragmentPosition = -1;
    private WindowInsetsCompat fragmentInsets;

    abstract protected int getStartPosition();

    abstract protected int getFragmentsCount();

    protected int getFragmentViewType(int position) {
        return 0;
    }

    abstract protected BaseFragment createBaseFragmentAt(int position);


    protected void onFragmentViewBound(BaseFragment fragment) {
    }

    protected void onViewPagerScrollEnd() {

    }

    protected void onViewPagerTabAnimationUpdate(boolean manual) {

    }


    protected FrameLayout createContentView(Context context) {
        return new FrameLayout(context);
    }

    @Override
    public View createView(Context context) {
        hasOwnBackground = true;
        contentView = createContentView(context);

        viewPager = new ViewPagerActivityPagerLayout(context);

        if (initialFragmentPosition == -1) {
            initialFragmentPosition = getStartPosition();
        }
        viewPager.currentPosition = initialFragmentPosition;
        viewPager.setAdapter(new ViewPagerFixed.Adapter() {
            @Override
            public int getItemCount() {
                return getFragmentsCount();
            }

            @Override
            public int getItemViewType(int position) {
                return getFragmentViewType(position);
            }

            @Override
            public View createView(int viewType) {
                return new ViewPagerFragmentRootLayout(context);
            }

            @Override
            public void bindView(View view, int position, int viewType) {
                final FrameLayout container = (FrameLayout) view;
                final BaseFragment fragment = prepareFragmentView(position, context);
                if (fragment == null) {
                    container.removeAllViews();
                    return;
                }
                final View fragmentView = fragment.getFragmentView();
                final ActionBar fragmentActionBar = fragment.getActionBar();
                final boolean separateActionBar = fragmentActionBar != null && fragmentActionBar.shouldAddToContainer();
                final View notificationPanel = fragment.getExistingInAppNotificationPanel();
                final boolean hasSiblingNotificationPanel = notificationPanel != null && notificationPanel.getParent() == container;
                final boolean alreadyBound = fragmentView.getParent() == container
                        && container.getChildCount() == (separateActionBar ? 2 : 1) + (hasSiblingNotificationPanel ? 1 : 0)
                        && (!separateActionBar || fragmentActionBar.getParent() == container);
                if (!alreadyBound) {
                    container.removeAllViews();
                    AndroidUtilities.removeFromParent(fragmentView);
                    container.addView(fragmentView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                    if (separateActionBar) {
                        AndroidUtilities.removeFromParent(fragmentActionBar);
                        container.addView(fragmentActionBar);
                    }
                    applyPageInsets(fragmentView);
                    ViewCompat.requestApplyInsets(container);
                }
                onFragmentViewBound(fragment);
                checkSystemBarColors();
            }
        });

        contentView.addView(viewPager, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        checkFragmentsVisibility();

        fragmentView = contentView;
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, this::onApplyWindowInsets);
        return fragmentView;
    }

    protected final BaseFragment prepareFragmentView(int position, Context context) {
        FragmentState state = fragmentsArr.get(position);
        final BaseFragment fragment;
        if (state != null) {
            fragment = state.fragment;
        } else {
            fragment = createBaseFragmentAt(position);
            if (fragment == null) {
                FileLog.e("ViewPagerActivity: null fragment at position " + position + " (skipping bind)");
                return null;
            }
            state = new FragmentState(fragment);
            fragmentsArr.put(position, state);
        }

        if (!state.onCreateCalled) {
            if (!fragment.onFragmentCreate()) {
                fragmentsArr.remove(position);
                return null;
            }
            state.onCreateCalled = true;
        }

        fragment.setParentLayout(getParentLayout());
        fragment.setSimpleMenuOverlayHost(ViewPagerActivity.this);
        if (fragment.getFragmentView() == null) {
            fragment.performCreateView(context);
            fragment.setTitleOverlayText(titleOverlay, titleOverlayId, titleOverlayAction);
        }

        final View root = fragment.getFragmentView();
        if (root != null && !fragment.hasOwnBackground() && root.getBackground() == null) {
            ThemeBind.backgroundColor(root, Theme.key_windowBackgroundWhite);
        }
        return root == null ? null : fragment;
    }

    protected final void applyPageInsets(View root) {
        if (fragmentInsets != null) ViewCompat.dispatchApplyWindowInsets(root, fragmentInsets);
    }

    protected void putFragmentAtPosition(int position, BaseFragment fragment) {
        fragmentsArr.put(position, new FragmentState(fragment));
    }

    protected int getSelectedFragmentPosition() {
        return viewPager == null ? initialFragmentPosition : viewPager.getSelectionForRebind();
    }

    protected void rebindSelectedFragment(int position) {
        initialFragmentPosition = position;
        if (viewPager != null) {
            viewPager.rebindCurrentPage(position);
        }
    }

    protected void swapFragmentPositions(int a, int b) {
        final FragmentState stateA = fragmentsArr.get(a);
        final FragmentState stateB = fragmentsArr.get(b);
        fragmentsArr.remove(a);
        fragmentsArr.remove(b);
        if (stateA != null) fragmentsArr.put(b, stateA);
        if (stateB != null) fragmentsArr.put(a, stateB);
        if (initialFragmentPosition == a) {
            initialFragmentPosition = b;
        } else if (initialFragmentPosition == b) {
            initialFragmentPosition = a;
        }
        if (viewPager != null && fragmentView != null) {
            final int current = viewPager.getCurrentPosition();
            if (current == a || current == b) {
                viewPager.setPosition(current == a ? b : a);
            }
        }
    }

    protected boolean canScrollBackward(MotionEvent ev) {
        return true;
    }

    protected boolean canScrollForward(MotionEvent ev) {
        return true;
    }

    @Override
    public ActionBar createActionBar(Context context) {
        return null;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }
    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    private int nextFragmentIndex(int index, int position) {
        final int count = fragmentsArr.size();
        if (index < count && fragmentsArr.keyAt(index) == position) {
            return index + 1;
        }
        int next = 0;
        while (next < count && fragmentsArr.keyAt(next) <= position) {
            next++;
        }
        return next;
    }

    @NonNull
    protected WindowInsetsCompat onApplyWindowInsets(@NonNull View v, @NonNull WindowInsetsCompat insets) {
        fragmentInsets = insets;
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null) {
                final View view = state.fragment.getFragmentView();
                if (view != null) {
                    ViewCompat.dispatchApplyWindowInsets(view, insets);
                }
            }
        }

        return WindowInsetsCompat.CONSUMED;
    }

    public boolean isPageTransitionRunning() {
        return viewPager != null && viewPager.isPageTransitionRunning();
    }

    public BaseFragment getCurrentVisibleFragment() {
        if (viewPager == null) {
            return null;
        }

        final int currentPosition = viewPager.getCurrentPosition();
        final FragmentState state = fragmentsArr.get(currentPosition);
        return state != null ? state.fragment : null;
    }

    public final boolean hasExposedPage(BaseFragment fragment) {
        final View root = fragment.getFragmentView();
        if (root == null || viewPager == null || fragmentView == null || viewPager.getParent() != fragmentView
                || viewPager.getMeasuredWidth() <= 0 || viewPager.getWidth() <= 0) return false;
        final ViewParent page = root.getParent();
        if (page == null || page.getParent() != viewPager) return false;
        final View[] pages = viewPager.getViewPages();
        if (page == pages[0]) {
            return isExposedPage(fragment, viewPager.getCurrentPosition(), viewPager.getCurrentPositionAlpha());
        }
        return page == pages[1]
                && isExposedPage(fragment, viewPager.getNextPosition(), viewPager.getNextPositionAlpha());
    }

    private boolean isExposedPage(BaseFragment fragment, int position, float exposure) {
        final FragmentState state = fragmentsArr.get(position);
        return exposure > 0f && state != null && state.fragment == fragment;
    }

    @Override
    public void clearViews() {
        final ViewPagerActivityPagerLayout oldPager = viewPager;
        initialFragmentPosition = getSelectedFragmentPosition();
        viewPager = null;
        fragmentInsets = null;
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null) {
                state.visibilityVersion++;
                if (state.isResumed) {
                    state.isResumed = false;
                    state.fragment.onPause();
                }
                if (fragmentsArr.get(position) == state) {
                    state.fragment.clearViews();
                }
            }
        }

        super.clearViews();
        if (oldPager != null) {
            oldPager.releasePageAnimations();
        }
    }

    protected void clearAllHiddenFragments() {
        final ViewPagerFixed pager = viewPager;
        if (pager == null) return;
        for (int a = 0, position; viewPager == pager && a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (pager.isPositionBound(position)) {
                continue;
            }

            if (state != null) {
                state.fragment.clearViews();
            }
        }
    }

    @Override
    public boolean isLightStatusBar() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return fragment != null && fragment.fragmentView != null ? fragment.isLightStatusBar() : super.isLightStatusBar();
    }

    @Override
    public void onRequestPermissionsResultFragment(int requestCode, String[] permissions, int[] grantResults) {
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null) {
            fragment.onRequestPermissionsResultFragment(requestCode, permissions, grantResults);
        }
    }

    @Override
    public boolean hasSheetAboveMenu() {
        final BaseFragment fragment = getCurrentVisibleFragment();
        return super.hasSheetAboveMenu() || fragment != null && fragment.hasSheetAboveMenu();
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (hasShownSheet()) {
            if (invoked) closeSheet();
            return false;
        }
        final BaseFragment fragment = getCurrentVisibleFragment();
        if (fragment != null && fragment.hasSheetAboveMenu()) {
            fragment.onBackPressed(invoked);
            return false;
        }
        if (handleMenuOverlayBack(invoked) || fragment != null && fragment.handleMenuOverlayBack(invoked)) {
            return false;
        }
        final SimpleActionBar simpleActionBar = fragment != null ? fragment.getSimpleActionBar() : null;
        if (simpleActionBar != null && simpleActionBar.hasBackAction()) {
            if (invoked) simpleActionBar.onBackPressed();
            return false;
        }
        if (fragment != null && !fragment.onBackPressed(invoked))
            return false;
        return super.onBackPressed(invoked);
    }


    @Override
    public void onThemeColorsChanged() {
        super.onThemeColorsChanged();
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null && state.fragment.fragmentView != null) {
                try {
                    state.fragment.onThemeColorsChanged();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null && state.fragment.fragmentView != null) {
                state.fragment.addThemeColorKeys(keys);
            }
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> arrayList = new ArrayList<>();

        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null && state.fragment.fragmentView != null) {
                ArrayList<ThemeDescription> descriptions = state.fragment.getThemeDescriptions();
                if (descriptions != null) {
                    arrayList.addAll(descriptions);
                }
            }
        }

        return arrayList;
    }



    private float visibilityByParent = 0;
    private boolean isResumed;
    private boolean isFullyVisible;

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null && state.onCreateCalled && state.fragment.getFragmentView() != null) {
                state.fragment.onConfigurationChanged(newConfig);
            }
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        isResumed = false;
        checkFragmentsVisibility();
    }

    @Override
    public void onResume() {
        super.onResume();
        isResumed = true;
        checkSystemBarColors();
        checkFragmentsVisibility();
    }

    @Override
    public void onTransitionAnimationProgress(boolean isOpen, float progress) {
        super.onTransitionAnimationProgress(isOpen, progress);
        visibilityByParent = isOpen ? progress : (1f - progress);
        checkFragmentsVisibility();
    }

    @Override
    public void onBecomeFullyHidden() {
        super.onBecomeFullyHidden();
        visibilityByParent = 0f;
        isFullyVisible = false;
        checkFragmentsVisibility();
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        visibilityByParent = 1f;
        isFullyVisible = true;
        checkFragmentsVisibility();
        checkSystemBarColors();
    }

    private int visibilityPass;

    protected final void checkFragmentsVisibility() {
        final ViewPagerFixed pager = viewPager;
        if (pager == null) {
            return;
        }
        final int pass = ++visibilityPass;
        final int currentPosition = pager.getCurrentPosition();
        final int nextPosition = pager.getNextPosition();
        final boolean measured = pager.getMeasuredWidth() > 0;
        final float currentVisibility = measured ? pager.getCurrentPositionAlpha() : 1f;
        final float nextVisibility = measured ? pager.getNextPositionAlpha() : 0f;
        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            if (viewPager != pager || pass != visibilityPass) return;
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null && state.fragment.fragmentView != null) {
                float visibility = position == currentPosition ? currentVisibility : 0f;
                if (position == nextPosition) {
                    visibility = Math.max(visibility, nextVisibility);
                }
                state.setVisibility(visibility, isResumed ? visibilityByParent : 0, isFullyVisible, isResumed);
            }
        }
    }

    protected void dropFragmentAtPosition(int position) {
        final FragmentState state = fragmentsArr.get(position);
        fragmentsArr.remove(position);
        if (state == null) {
            return;
        }
        if (state.onCreateCalled && !state.fragment.isFinished) {
            if (state.fragment.getFragmentView() != null) {
                state.setVisibility(0f, 0f, false, false);
            }
            state.fragment.onFragmentDestroy();
        }
        state.fragment.setSimpleMenuOverlayHost(null);
        state.fragment.setParentLayout(null);
        AndroidUtilities.removeFromParent(state.fragment.getFragmentView());
        AndroidUtilities.removeFromParent(state.fragment.getActionBar());
    }

    @Override
    public void onFragmentDestroy() {
        final ViewPagerActivityPagerLayout oldPager = viewPager;
        viewPager = null;
        fragmentInsets = null;
        super.onFragmentDestroy();
        while (fragmentsArr.size() > 0) {
            dropFragmentAtPosition(fragmentsArr.keyAt(fragmentsArr.size() - 1));
        }
        if (oldPager != null) {
            oldPager.releasePageAnimations();
        }
    }

    private String titleOverlay;
    private int titleOverlayId;
    private Runnable titleOverlayAction;

    @Override
    public void setTitleOverlayTextIfActionBarAttached(String title, int titleId, Runnable action) {
        setTitleOverlayText(title, titleId, action);
    }

    @Override
    public void setTitleOverlayText(String title, int titleId, Runnable action) {
        super.setTitleOverlayText(title, titleId, action);
        this.titleOverlay = title;
        this.titleOverlayId = titleId;
        this.titleOverlayAction = action;

        for (int a = 0, position; a < fragmentsArr.size(); a = nextFragmentIndex(a, position)) {
            position = fragmentsArr.keyAt(a);
            final FragmentState state = fragmentsArr.valueAt(a);
            if (state != null) {
                state.fragment.setTitleOverlayText(title, titleId, action);
            }
        }
    }



    /* * */

    protected static class FragmentState {
        public final @NonNull BaseFragment fragment;
        private boolean onCreateCalled;

        private boolean isFullyVisible;
        private boolean isResumed;
        private boolean isInAnimation;

        private float lastVisibility;
        private float lastVisibilityByViewPage;

        private int visibilityVersion;

        public void setVisibility(float visibilityByViewPage, float visibilityByParent, boolean parentIsFullyVisible, boolean parentIsResumed) {
            final int version = ++visibilityVersion;
            final boolean appearing = lastVisibilityByViewPage <= 0 && visibilityByViewPage > 0 && parentIsResumed;
            lastVisibilityByViewPage = visibilityByViewPage;
            if (appearing && fragment instanceof MainTabsActivity.TabFragmentDelegate delegate) {
                delegate.onParentTabAppear();
                if (version != visibilityVersion) return;
            }
            if (!isResumed && visibilityByViewPage > 0 && parentIsResumed && fragment.fragmentView != null) {
                isResumed = true;
                fragment.onResume();
                if (version != visibilityVersion) return;
            }

            final float oldVisibility = lastVisibility;
            final float newVisibility = visibilityByViewPage * visibilityByParent;
            lastVisibility = newVisibility;

            final boolean isOpen = newVisibility > oldVisibility;
            final boolean backward = false; // todo: support backward

            if (!isInAnimation && (oldVisibility == 0 || oldVisibility == 1f) && oldVisibility != newVisibility && (Math.abs(oldVisibility - newVisibility) != 1f)) {
                isInAnimation = true;
                fragment.onTransitionAnimationStart(isOpen, backward);
                if (version != visibilityVersion) return;
            }
            if (isInAnimation && oldVisibility != newVisibility) {
                fragment.onTransitionAnimationProgress(isOpen, isOpen ? newVisibility : (1f - newVisibility));
                if (version != visibilityVersion) return;
            }
            if (isInAnimation && (newVisibility == 0 || newVisibility == 1f)) {
                isInAnimation = false;
                fragment.onTransitionAnimationEnd(isOpen, backward);
                if (version != visibilityVersion) return;
            }
            if (!isFullyVisible && newVisibility >= 1) {
                isFullyVisible = true;
                fragment.onBecomeFullyVisible();
                if (version != visibilityVersion) return;
            }
            if (isFullyVisible && (newVisibility == 0 && !parentIsFullyVisible || visibilityByViewPage == 0)) {
                isFullyVisible = false;
                fragment.onBecomeFullyHidden();
                if (version != visibilityVersion) return;
            }
            if (isResumed && (newVisibility == 0 && !parentIsResumed || visibilityByViewPage == 0)) {
                isResumed = false;
                fragment.onPause();
            }
        }

        private FragmentState(@NonNull BaseFragment fragment) {
            this.fragment = fragment;
        }
    }

    public class ViewPagerActivityPagerLayout extends ViewPagerFixed {

        public ViewPagerActivityPagerLayout(@NonNull Context context) {
            super(context);
        }

        private boolean tabletLayout;
        public void setTabletLayout(boolean tabletLayout) {
            if (this.tabletLayout == tabletLayout) return;
            this.tabletLayout = tabletLayout;
            invalidate();
        }

        private final Path clipPath = new Path();

        @Override
        protected void dispatchDraw(@NonNull Canvas canvas) {
            if (tabletLayout) {
                clipPath.rewind();
                final float r = dpf2(24);
                AndroidUtilities.rectTmp.set(0, AndroidUtilities.statusBarHeight, getWidth(), getHeight());
                clipPath.addRoundRect(AndroidUtilities.rectTmp, r, r, Path.Direction.CW);
                canvas.save();
                canvas.clipPath(clipPath);
            }
            super.dispatchDraw(canvas);
            if (tabletLayout) {
                canvas.restore();
            }
        }

        @Override
        protected void onScrollEnd() {
            super.onScrollEnd();
            onViewPagerScrollEnd();
            checkFragmentsVisibility();
        }

        @Override
        protected float getAvailableTranslationX() {
            return getMeasuredWidth();
        }

        @Override
        protected void onItemSelected(View currentPage, View oldPage, int position, int oldPosition) {
            super.onItemSelected(currentPage, oldPage, position, oldPosition);
            checkFragmentsVisibility();
        }

        @Override
        public void onTabAnimationUpdate(boolean manual) {
            super.onTabAnimationUpdate(manual);
            onViewPagerTabAnimationUpdate(manual);
            checkFragmentsVisibility();
            checkSystemBarColors();
        }

        @Override
        protected boolean canScrollBackward(MotionEvent e) {
            return ViewPagerActivity.this.canScrollBackward(e);
        }

        @Override
        protected boolean canScrollForward(MotionEvent e) {
            return ViewPagerActivity.this.canScrollForward(e);
        }

        @Override
        protected long getManualScrollDuration() {
            return 320L;
        }

        @Override
        public void setLayoutParams(ViewGroup.LayoutParams params) {
            super.setLayoutParams(params);
        }

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
        }
    }

    protected void drawPageChrome(FrameLayout page, Canvas canvas) {
    }

    private class ViewPagerFragmentRootLayout extends FrameLayout {
        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            drawPageChrome(this, canvas);
        }

        public ViewPagerFragmentRootLayout(@NonNull Context context) {
            super(context);
        }
    }
}
