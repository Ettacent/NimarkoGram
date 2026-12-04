/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Components;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.animation.Animator;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.transition.ChangeBounds;
import android.transition.Transition;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.transition.TransitionValues;
import android.transition.Visibility;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import app.nimarkogram.messenger.infocards.InfoCardsConfig;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Adapters.FiltersView;
import org.telegram.ui.Components.blur3.drawable.BlurredBackgroundDrawable;

import java.util.ArrayList;

import me.vkryl.android.AnimatorUtils;
import me.vkryl.android.animator.BoolAnimator;
import me.vkryl.android.animator.FactorAnimator;

import java.util.HashSet;
@SuppressLint("ViewConstructor")
public class FragmentSearchField extends FrameLayout implements FactorAnimator.Target, Theme.Colorable {
    private static final int ANIMATOR_ID_CLOSE_BUTTON_VISIBLE = 0;
    private static final int ANIMATOR_ID_SEARCH_ICON_VISIBLE = 1;
    private static final int ANIMATOR_ID_SEARCH_FILTERS_WIDTH = 2;
    private static final int ANIMATOR_ID_INFO_CARDS_VISIBLE = 3;

    private final BoolAnimator animatorCloseIconVisible = new BoolAnimator(ANIMATOR_ID_CLOSE_BUTTON_VISIBLE, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, false);
    private final BoolAnimator animatorSearchIconVisible = new BoolAnimator(ANIMATOR_ID_SEARCH_ICON_VISIBLE, this, CubicBezierInterpolator.EASE_OUT_QUINT, 380, true);
    private final FactorAnimator animatorSearchFiltersWidth = new FactorAnimator(ANIMATOR_ID_SEARCH_FILTERS_WIDTH, this, AnimatorUtils.DECELERATE_INTERPOLATOR, 280);

    private final BoolAnimator animatorInfoCardsVisible = new BoolAnimator(ANIMATOR_ID_INFO_CARDS_VISIBLE, this, CubicBezierInterpolator.EASE_OUT_QUINT, 250, true);

    private final Theme.ResourcesProvider resourcesProvider;

    private final ImageView searchIcon;
    private final ImageView closeIcon;
    private final LinearLayout additionalIconsLayout;

    private app.nimarkogram.messenger.infocards.InfoCardStripView infoCards;
    private boolean infoCardsSuppressed;
    private boolean searchIconOnRight;
    private final boolean withInfoCards;
    private boolean closeButtonForcedVisible;
    public final EditTextBoldCursor editText;
    private BlurredBackgroundDrawable blurredBackgroundDrawable;

    public FragmentSearchField(Context context, Theme.ResourcesProvider resourcesProvider) {
        this(context, resourcesProvider, false);
    }

    public FragmentSearchField(Context context, Theme.ResourcesProvider resourcesProvider, boolean withInfoCards) {
        super(context);
        this.withInfoCards = withInfoCards;
        this.resourcesProvider = resourcesProvider;

        editText = new EditTextBoldCursor(context) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                setPivotX(getPaddingLeft());
                setPivotY(getMeasuredHeight() / 2.0f);
            }

            @Override
            public boolean onKeyDown(int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_DEL && editText.length() == 0 && hasRemovableFilters()) {
                    if (hasRemovableFilters()) {
                        FiltersView.MediaFilterData filterToRemove = currentSearchFilters.get(currentSearchFilters.size() - 1);
                        if (searchFiltersListener != null) {
                            searchFiltersListener.onSearchFilterCleared(filterToRemove);
                        }
                        removeSearchFilter(filterToRemove);
                    }
                    return true;
                }
                return super.onKeyDown(keyCode, event);
            }
        };
        editText.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        editText.setCursorWidth(1.5f);
        editText.setInputType(editText.getInputType() | InputType.TYPE_TEXT_VARIATION_FILTER);
        editText.setSingleLine(true);
        editText.setBackground(null);
        editText.setVerticalScrollBarEnabled(false);
        editText.setHorizontalScrollBarEnabled(false);
        editText.setPadding(dp(48), 0, dp(48), 0);
        editText.setClipToPadding(true);
        editText.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editText.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL);
        editText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (!currentSearchFilters.isEmpty()) {
                    if (s.length() > 0 && selectedFilterIndex >= 0) {
                        selectedFilterIndex = -1;
                        onFiltersChanged();
                    }
                }
                checkCloseButtonVisible();
            }
        });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            editText.setLocalePreferredLineHeightForMinimumUsed(false);
        }
        addView(editText, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.FILL, 0, 0, 0, 0));

        searchIcon = new ImageView(context);
        searchIcon.setScaleType(ImageView.ScaleType.CENTER);
        searchIcon.setImageResource(R.drawable.outline_search_1_24);
        addView(searchIcon, LayoutHelper.createFrame(24, 24, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT), 12, 0, 12, 0));

        additionalIconsLayout = new LinearLayout(context);
        additionalIconsLayout.setOrientation(LinearLayout.HORIZONTAL);
        addView(additionalIconsLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), 32, 0, 32, 0));

        closeIcon = new ImageView(context);
        closeIcon.setScaleType(ImageView.ScaleType.CENTER);
        closeIcon.setImageResource(R.drawable.miniplayer_close);
        closeIcon.setVisibility(GONE);
        closeIcon.setOnClickListener(v -> {
            if (hasRemovableFilters()) {
                if (searchFiltersListener != null) {
                    searchFiltersListener.hideActionMode();
                }
                for (int i = 0; i < currentSearchFilters.size(); i++) {
                    if (searchFiltersListener != null && currentSearchFilters.get(i).removable) {
                        searchFiltersListener.onSearchFilterCleared(currentSearchFilters.get(i));
                    }
                }
                clearSearchFilters();
            } else if (onCloseSearch != null) {
                onCloseSearch.run();
            } else {
                editText.getText().clear();
            }
        });
        addView(closeIcon, LayoutHelper.createFrame(24, 24, Gravity.CENTER_VERTICAL | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), 12, 0, 12, 0));

        searchFilterLayout = new LinearLayout(getContext()) {
            private final Rect touchClip = new Rect();

            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN && getClipBounds(touchClip)
                        && (event.getX() < touchClip.left || event.getX() >= touchClip.right
                        || event.getY() < touchClip.top || event.getY() >= touchClip.bottom)) {
                    return false;
                }
                return super.dispatchTouchEvent(event);
            }
            @Override
            protected void onLayout(boolean changed, int l, int t, int r, int b) {
                animatorSearchFiltersWidth.animateTo(getMeasuredWidth());
                super.onLayout(changed, l, t, r, b);
            }
        };
        searchFilterLayout.setOrientation(LinearLayout.HORIZONTAL);
        searchFilterLayout.setVisibility(View.VISIBLE);
        addView(searchFilterLayout, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, 32, (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.CENTER_VERTICAL, 4, 0, 4, 0));

        if (withInfoCards) {

            setClipChildren(false);
            setClipToPadding(false);
            infoCards = new app.nimarkogram.messenger.infocards.InfoCardStripView(context, resourcesProvider) {
                @Override
                public boolean dispatchTouchEvent(MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                            && (!animatorInfoCardsVisible.getValue() || infoCardsSuppressed)) return false;
                    return super.dispatchTouchEvent(event);
                }
            };
            infoCards.setVisibilityFactor(1f);

            addView(infoCards, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT,
                    (InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT), 6, 0, 6, 0));
        }

        setWillNotDraw(false);
        checkUi_editTextPaddings();
        updateColors();
    }
    public void setHintText(CharSequence text, boolean animated) {
        editText.setHintText(text, animated);
    }

    public void addAdditionalIcon(View icon) {
        additionalIconsLayout.addView(icon);
    }

    private Drawable bg;

    @Override
    protected void dispatchDraw(@NonNull Canvas canvas) {
        canvas.save();
        if (bg != null) {
            bg.setBounds(
                getPaddingLeft(),
                getPaddingTop(),
                getWidth() - getPaddingRight(),
                getHeight() - getPaddingBottom()
            );
            bg.draw(canvas);
        }
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.setBounds(
                    getPaddingLeft() - dp(4),
                    getPaddingTop() - dp(4),
                    getWidth() - getPaddingRight() + dp(4),
                    (getHeight() - getPaddingBottom()) + dp(4));
            blurredBackgroundDrawable.draw(canvas);
        }
        super.dispatchDraw(canvas);
        canvas.restore();
    }

    public void setupBlurredBackground(BlurredBackgroundDrawable drawable) {
        drawable.setRadius(dp(20));
        drawable.setPadding(dp(4));
        blurredBackgroundDrawable = drawable;
    }
    @Override
    protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        float factor = animatorInfoCardsVisible.getFloatValue();
        if (child != infoCards || factor >= 1f || infoCardsSuppressed) {
            return super.drawChild(canvas, child, drawingTime);
        }
        int save = canvas.save();
        try {
            boolean left = InfoCardsConfig.isOnLeft();
            canvas.clipRect(left ? child.getLeft() - dp(4) : 0, -dp(8),
                    left ? getWidth() : child.getRight() + dp(4), getHeight() + dp(8));
            return super.drawChild(canvas, child, drawingTime);
        } finally {
            canvas.restoreToCount(save);
        }
    }
    public void setInfoCardsGlassBackgroundFactory(
            org.telegram.ui.Components.blur3.BlurredBackgroundDrawableViewFactory factory) {
        if (infoCards != null) infoCards.setGlassBackgroundFactory(factory);
    }

    public void setBlurredBackgroundVisibility(float visibility) {
        final int alpha = (int) (255 * visibility);
        boolean changed = false;
        if (blurredBackgroundDrawable != null) {
            if (blurredBackgroundDrawable.getAlpha() != alpha) {
                blurredBackgroundDrawable.setAlpha(alpha);
                changed = true;
            }
        }
        if (bg != null) {
            if (bg.getAlpha() != (255 - alpha)) {
                bg.setAlpha(255 - alpha);
                changed = true;
            }
        }
        if (changed) {
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (infoCards != null) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) infoCards.getLayoutParams();
            params.gravity = InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT;
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        checkUi_editTextPaddings();
    }

    private void checkUi_editTextPaddings() {
        final boolean cardsEnabled = infoCards != null && !infoCardsSuppressed
                && InfoCardsConfig.isEnabled() && infoCards.getChildCount() > 0;
        searchIconOnRight = cardsEnabled && InfoCardsConfig.isOnLeft() && !LocaleController.isRTL;
        final int filtersWidth = (int) animatorSearchFiltersWidth.getFactor() + dp(6);
        int pStart = Math.max(filtersWidth, dp(searchIconOnRight ? 12 : 48));
        int pEnd = dp(48) + additionalIconsLayout.getMeasuredWidth();
        int cardInset = 0;
        boolean cardsAtStart = false;
        float cardFactor = 0f;
        if (cardsEnabled && infoCards.getVisibility() != GONE) {
            cardFactor = Math.max(0f, Math.min(1f, animatorInfoCardsVisible.getFloatValue()));
            cardInset = Math.round((infoCards.getMeasuredWidth() + dp(12)) * cardFactor);
            cardsAtStart = InfoCardsConfig.isOnLeft() != LocaleController.isRTL;
            if (cardsAtStart) {
                pStart += cardInset;
            } else {
                pEnd = Math.max(pEnd, Math.round(infoCards.getMeasuredWidth() * cardFactor) + dp(12));
            }
        }
        if (infoCards != null) {
            boolean left = InfoCardsConfig.isOnLeft();
            int cardWidth = infoCards.getMeasuredWidth();
            infoCards.setPivotX(left ? 0f : cardWidth);
            infoCards.setTranslationX(cardFactor > 0f
                    ? (left ? -1f : 1f) * (infoCards.getScaleX() - cardFactor) * cardWidth : 0f);
        }
        float startOffset = cardsAtStart ? cardInset * (LocaleController.isRTL ? -1f : 1f) : 0f;
        searchIcon.setTranslationX(searchIconOnRight
                ? Math.max(0, getMeasuredWidth() - getPaddingLeft() - getPaddingRight() - dp(48))
                : startOffset);
        searchFilterLayout.setTranslationX(startOffset);
        updateSearchIconVisibility();

        final int width = editText.getMeasuredWidth();
        final int pLeft = Math.min(width, LocaleController.isRTL ? pEnd : pStart);
        final int pRight = Math.min(Math.max(0, width - pLeft), LocaleController.isRTL ? pStart : pEnd);

        AndroidUtilities.rectTmp2.set(
            pLeft, 0,
            editText.getMeasuredWidth() - pRight,
            editText.getMeasuredHeight()
        );
        editText.setClipBounds(AndroidUtilities.rectTmp2);
        editText.setPadding(pLeft, 0, pRight, 0);
        int filterWidth = searchFilterLayout.getMeasuredWidth();
        int filterVisibleWidth = Math.max(0, Math.min(filterWidth,
                width - (cardsAtStart ? cardInset : 0) - pEnd - dp(4)));
        AndroidUtilities.rectTmp2.set(LocaleController.isRTL ? filterWidth - filterVisibleWidth : 0, 0,
                LocaleController.isRTL ? filterWidth : filterVisibleWidth, searchFilterLayout.getMeasuredHeight());
        searchFilterLayout.setClipBounds(AndroidUtilities.rectTmp2);
    }

    private void updateSearchIconVisibility() {
        float factor = animatorSearchIconVisible.getFloatValue();
        if (searchIconOnRight) {
            factor *= 1f - animatorCloseIconVisible.getFloatValue();
        }
        FragmentFloatingButton.setAnimatedVisibility(searchIcon, factor);
    }

    public boolean isSectionBackground;
    public void setSectionBackground() {
        isSectionBackground = true;
        setPadding(dp(3), dp(3), dp(3), dp(3));
        updateColors();
    }

    private boolean isWhiteBackground;

    public void setWhiteBackground() {
        isWhiteBackground = true;
        updateColors();
    }

    @Override
    public void updateColors() {
        final boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
        bg = isSectionBackground ?
            Theme.createRoundRectDrawableShadowed(dp(20), getThemedColor(Theme.key_windowBackgroundWhite)) :
            Theme.createRoundRectDrawable(dp(20), isWhiteBackground ? getThemedColor(Theme.key_windowBackgroundWhite) : getThemedColor(Theme.key_windowBackgroundWhiteBlackText, isDark ? 0.07f : 0.05f));
        searchIcon.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlackText, 0.6f), PorterDuff.Mode.MULTIPLY);
        closeIcon.setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlackText, 0.6f), PorterDuff.Mode.MULTIPLY);
        closeIcon.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 1, dp(17)));
        editText.setHintTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText, 0.5f));
        editText.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
        editText.setCursorColor(getThemedColor(Theme.key_groupcreate_cursor));
        if (blurredBackgroundDrawable != null) {
            blurredBackgroundDrawable.updateColors();
        }

        for (int i = 0, N = additionalIconsLayout.getChildCount(); i < N; i++) {
            final View view = additionalIconsLayout.getChildAt(i);
            if (view instanceof ActionBarMenuItem) {
                final ActionBarMenuItem item = (ActionBarMenuItem) view;
                if (item.getIconView() != null) {
                    item.getIconView().setColorFilter(getThemedColor(Theme.key_windowBackgroundWhiteBlackText, 0.6f), PorterDuff.Mode.MULTIPLY);
                }
                view.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_listSelector), 1, dp(17)));
            }
        }

        for (int i = 0, N = searchFilterLayout.getChildCount(); i < N; i++) {
            if (searchFilterLayout.getChildAt(i) instanceof ActionBarMenuItem.SearchFilterView) {
                ((ActionBarMenuItem.SearchFilterView) searchFilterLayout.getChildAt(i)).updateColors();
            }
        }

        invalidate();
    }

    @Override
    public void addColorKeys(HashSet<Integer> colors) {
        colors.add(Theme.key_windowBackgroundWhite);
        colors.add(Theme.key_windowBackgroundWhiteBlackText);
        colors.add(Theme.key_listSelector);
        colors.add(Theme.key_groupcreate_cursor);
    }
    private int getThemedColor(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    private int getThemedColor(int key, float alpha) {
        return Theme.multAlpha(getThemedColor(key), alpha);
    }

    private Runnable onCloseSearch;

    public void useAccessibleSearchControls() {
        editText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        closeIcon.setContentDescription(LocaleController.getString(R.string.Close));
        closeIcon.setLayoutParams(LayoutHelper.createFrame(48, 48, Gravity.CENTER_VERTICAL
                | (LocaleController.isRTL ? Gravity.LEFT : Gravity.RIGHT), -4, 0, -4, 0));
        searchIcon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setCloseButtonOnClickListener(Runnable onCloseSearch) {
        this.onCloseSearch = onCloseSearch;
    }

    public void setCloseButtonVisible(boolean visible) {
        closeButtonForcedVisible = visible;
        checkCloseButtonVisible();
    }
    public void setInfoCardsSuppressed(boolean suppressed) {
        if (infoCardsSuppressed == suppressed) return;
        infoCardsSuppressed = suppressed;
        if (infoCards != null) {
            infoCards.setVisibilityFactor(suppressed ? 0f : animatorInfoCardsVisible.getFloatValue());
        }
        checkUi_editTextPaddings();
    }

    private long closeButtonHideDuration = -1;

    public void setCloseButtonHideDuration(long duration) {
        closeButtonHideDuration = duration;
    }

    private void checkCloseButtonVisible() {
        boolean searching = closeButtonForcedVisible || editText.length() > 0;
        boolean cancelCardTouch = searching && infoCards != null && animatorInfoCardsVisible.getValue();
        if (closeButtonHideDuration > 0 && searching != animatorCloseIconVisible.getValue()) {
            animatorCloseIconVisible.setDuration(searching ? 380 : closeButtonHideDuration);
            animatorCloseIconVisible.setInterpolator(searching ? CubicBezierInterpolator.EASE_OUT_QUINT : CubicBezierInterpolator.EASE_OUT);
        }
        animatorCloseIconVisible.setValue(searching, true);
        animatorInfoCardsVisible.setValue(!searching, true);
        if (cancelCardTouch) {
            MotionEvent cancel = AndroidUtilities.emptyMotionEvent();
            try {
                infoCards.dispatchTouchEvent(cancel);
            } finally {
                cancel.recycle();
            }
        }
    }

    @Override
    public void onFactorChanged(int id, float factor, float fraction, FactorAnimator callee) {
        if (id == ANIMATOR_ID_CLOSE_BUTTON_VISIBLE) {
            FragmentFloatingButton.setAnimatedVisibility(closeIcon, factor);
            closeIcon.setRotation((1 - factor) * 90);
            updateSearchIconVisibility();
        } else if (id == ANIMATOR_ID_SEARCH_ICON_VISIBLE) {
            updateSearchIconVisibility();
        } else if (id == ANIMATOR_ID_SEARCH_FILTERS_WIDTH) {
            checkUi_editTextPaddings();
        } else if (id == ANIMATOR_ID_INFO_CARDS_VISIBLE) {
            if (infoCards != null) infoCards.setVisibilityFactor(infoCardsSuppressed ? 0f : factor);
            checkUi_editTextPaddings();
        }
    }

    public interface SearchFiltersListener {
        void onSearchFilterCleared(FiltersView.MediaFilterData filterData);
        void hideActionMode();
    }

    private final AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();
    private final ArrayList<FiltersView.MediaFilterData> currentSearchFilters = new ArrayList<>();
    private final LinearLayout searchFilterLayout;
    private SearchFiltersListener searchFiltersListener;
    private int selectedFilterIndex;

    private boolean hasRemovableFilters() {
        if (currentSearchFilters.isEmpty()) {
            return false;
        }
        for (int i = 0; i < currentSearchFilters.size(); i++) {
            if (currentSearchFilters.get(i).removable) {
                return true;
            }
        }
        return false;
    }

    public void setSearchFiltersListener(SearchFiltersListener searchFiltersListener) {
        this.searchFiltersListener = searchFiltersListener;
    }

    public void addSearchFilter(FiltersView.MediaFilterData filter) {
        currentSearchFilters.add(filter);
        if (true                                     ) {
            selectedFilterIndex = currentSearchFilters.size() - 1;
        }
        onFiltersChanged();
    }

    public void removeSearchFilter(FiltersView.MediaFilterData filter) {
        if (!filter.removable) {
            return;
        }
        currentSearchFilters.remove(filter);
        if (selectedFilterIndex < 0 || selectedFilterIndex > currentSearchFilters.size() - 1) {
            selectedFilterIndex = currentSearchFilters.size() - 1;
        }
        onFiltersChanged();
        if (searchFiltersListener != null) {
            searchFiltersListener.hideActionMode();
        }
    }

    public void clearSearchFiltersWithCallback() {
        if (!currentSearchFilters.isEmpty()) {
            if (searchFiltersListener != null) {
                for (int i = 0; i < currentSearchFilters.size(); i++) {
                    if ( currentSearchFilters.get(i).removable) {
                        searchFiltersListener.onSearchFilterCleared(currentSearchFilters.get(i));
                    }
                }
            }

        }
    }

    public void clearSearchFilters() {
        for (int i = 0; i < currentSearchFilters.size(); i++) {
            if (currentSearchFilters.get(i).removable) {
                currentSearchFilters.remove(i);
                i--;
            }
        }
        onFiltersChanged();
    }

    private void onFiltersChanged() {
        final boolean visible = !currentSearchFilters.isEmpty();

        animatorSearchIconVisible.setValue(!visible, true);

        ArrayList<FiltersView.MediaFilterData> localFilters = new ArrayList<>(currentSearchFilters);

        if (true                                                                ) {
            TransitionSet transition = new TransitionSet();
            ChangeBounds changeBounds = new ChangeBounds();
            changeBounds.setDuration(150);
            transition.addTransition(new Visibility() {
                @Override
                public Animator onAppear(ViewGroup sceneRoot, View view, TransitionValues startValues, TransitionValues endValues) {
                    if (view instanceof ActionBarMenuItem.SearchFilterView) {
                        AnimatorSet set = new AnimatorSet();
                        set.playTogether(
                                ObjectAnimator.ofFloat(view, View.ALPHA, 0, 1f),
                                ObjectAnimator.ofFloat(view, View.SCALE_X, 0.5f, 1f),
                                ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.5f, 1f)
                        );
                        set.setInterpolator(CubicBezierInterpolator.DEFAULT);
                        return set;
                    }
                    return ObjectAnimator.ofFloat(view, View.ALPHA, 0, 1f);
                }
                @Override
                public Animator onDisappear(ViewGroup sceneRoot, View view, TransitionValues startValues, TransitionValues endValues) {
                    if (view instanceof ActionBarMenuItem.SearchFilterView) {
                        AnimatorSet set = new AnimatorSet();
                        set.playTogether(
                                ObjectAnimator.ofFloat(view, View.ALPHA, view.getAlpha(), 0f),
                                ObjectAnimator.ofFloat(view, View.SCALE_X,  view.getScaleX(), 0.5f),
                                ObjectAnimator.ofFloat(view, View.SCALE_Y,  view.getScaleX(), 0.5f)
                        );
                        set.setInterpolator(CubicBezierInterpolator.DEFAULT);
                        return set;
                    }
                    return ObjectAnimator.ofFloat(view, View.ALPHA, 1f, 0);
                }
            }.setDuration(150)).addTransition(changeBounds);
            transition.setOrdering(TransitionSet.ORDERING_TOGETHER);
            transition.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            transition.addListener(new Transition.TransitionListener() {
                @Override
                public void onTransitionStart(Transition transition) {
                    notificationsLocker.lock();
                }

                @Override
                public void onTransitionEnd(Transition transition) {
                    notificationsLocker.unlock();
                }

                @Override
                public void onTransitionCancel(Transition transition) {
                    notificationsLocker.unlock();
                }

                @Override
                public void onTransitionPause(Transition transition) {

                }

                @Override
                public void onTransitionResume(Transition transition) {

                }
            });
            TransitionManager.beginDelayedTransition(searchFilterLayout, transition);
        }

        for (int i = 0; i < searchFilterLayout.getChildCount(); i++) {
            boolean removed = localFilters.remove(((ActionBarMenuItem.SearchFilterView) searchFilterLayout.getChildAt(i)).getFilter());
            if (!removed) {
                searchFilterLayout.removeViewAt(i);
                i--;
            }
        }

        for (int i = 0; i < localFilters.size(); i++) {
            FiltersView.MediaFilterData filter = localFilters.get(i);
            ActionBarMenuItem.SearchFilterView searchFilterView;
            if (filter.reaction != null) {
                searchFilterView = new ActionBarMenuItem.ReactionFilterView(getContext(), resourcesProvider, false);
            } else {
                searchFilterView = new ActionBarMenuItem.SearchFilterView(getContext(), resourcesProvider, false);
            }

            searchFilterView.setGlass();
            searchFilterView.setData(filter);
            searchFilterView.setOnClickListener(view -> {
                int index = currentSearchFilters.indexOf(searchFilterView.getFilter());
                if (selectedFilterIndex != index) {
                    selectedFilterIndex = index;
                    onFiltersChanged();
                    return;
                }
                if (searchFilterView.getFilter().removable) {
                    if (!searchFilterView.isSelectedForDelete()) {
                        searchFilterView.setSelectedForDelete(true);
                    } else {
                        FiltersView.MediaFilterData filterToRemove = searchFilterView.getFilter();
                        removeSearchFilter(filterToRemove);

                        if (searchFiltersListener != null) {
                            searchFiltersListener.onSearchFilterCleared(filterToRemove);
                        }
                    }
                }
            });
            searchFilterLayout.addView(searchFilterView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, 0, LocaleController.isRTL ? 6 : 0, 0, LocaleController.isRTL ? 0 : 6, 0));
        }

        for (int i = 0; i < searchFilterLayout.getChildCount(); i++) {
            ((ActionBarMenuItem.SearchFilterView) searchFilterLayout.getChildAt(i)).setExpanded(i == selectedFilterIndex);
        }
        searchFilterLayout.setTag(visible ? 1 : null);
    }
}
