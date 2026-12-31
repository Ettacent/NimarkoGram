/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.content.Context;
import android.text.BidiFormatter;
import android.text.TextUtils;
import android.view.Gravity;

import app.nimarkogram.messenger.infocards.BaseInfoCard;
import app.nimarkogram.messenger.infocards.InfoCardsConfig;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ItemOptions;

import static org.telegram.messenger.LocaleController.getString;

public final class UserMetricCard extends BaseInfoCard {
    private static final String NO_VALUE = "N/A";

    private UserCard spec;
    private String value;
    private boolean failed, forceRequested, pending;
    private CardSource.Handle handle;
    private ItemOptions menu;
    private BaseFragment refreshOwner;
    private int generation;
    private final Runnable updateWhenVisible = this::fetchIfVisible;

    public UserMetricCard(Context context, Theme.ResourcesProvider provider, UserCard spec) {
        super(context, provider);
        this.spec = spec;
        setIconPair(R.drawable.msg_stats, R.drawable.msg_text_check);
        setText(spec.title, false);
    }

    @Override public int getCardId() { return spec == null ? -1 : spec.id; }
    @Override public long getRefreshInterval() { return 300_000L; }

    @Override protected boolean isBranded() { return true; }

    public boolean isCurrentDefinition() {
        if (spec == null) return false;
        try {
            UserCard current = UserCards.get(spec.id);
            if (current == spec) return true;
            if (current == null || !current.url.equals(spec.url) || !current.path.equals(spec.path)
                    || !current.title.equals(spec.title) || !current.suffix.equals(spec.suffix)) return false;
            spec = current;
            updateColors();
            return true;
        } catch (UserCards.StorageException unavailable) {
            return false;
        }
    }

    @Override public void onUpdateData(boolean force) {
        if (spec == null || !isAttachedToWindow() || !InfoCardsConfig.isEnabled()) return;
        forceRequested |= force;
        removeCallbacks(updateWhenVisible);
        post(updateWhenVisible);
    }

    private void fetchIfVisible() {
        boolean force = forceRequested;
        forceRequested = false;
        BaseFragment requestedBy = refreshOwner;
        refreshOwner = null;
        if (requestedBy != null && getVisibleMenuFragment() != requestedBy) return;
        if (pending) return;
        if (!isAttachedToWindow() || !isShown() || getWindowVisibility() != VISIBLE
                || !InfoCardsConfig.isEnabled() || !isCurrentDefinition()) {
            dismissMenu();
            return;
        }
        if (!force && (value != null || failed) && !isRefreshDue()) return;
        final int token = ++generation;
        pending = true;
        CardSource.Handle subscription = CardSource.load(spec, force, (result, error) -> {
            if (token != generation) return;
            pending = false;
            handle = null;
            if (isLoading()) stopLoading();
            if (!isAttachedToWindow() || !InfoCardsConfig.isEnabled() || !isCurrentDefinition()) {
                dismissMenu();
                return;
            }
            failed = error || result == null || TextUtils.getTrimmedLength(result) == 0;
            if (!failed) value = result;
            markTimedResult(android.os.SystemClock.elapsedRealtime());
            setText(value == null ? NO_VALUE : formattedValue(), true);
            updateColors();
        });
        if (token == generation && pending) {
            handle = subscription;
            if (value == null && !failed && !force) startLoading();
        } else if (subscription != null) {
            subscription.cancel();
        }
    }

    private String formattedValue() {
        BidiFormatter bidi = BidiFormatter.getInstance(LocaleController.isRTL);
        return bidi.unicodeWrap(value) + (TextUtils.isEmpty(spec.suffix) ? "" : " " + bidi.unicodeWrap(spec.suffix));
    }

    @Override public void setContentDescription(CharSequence description) {
        if (failed && description != null) {
            String unavailable = getString(R.string.NM_CardsCustom_Unavailable);
            description = spec.title + ", " + (value == null ? unavailable
                    : formattedValue() + ", " + unavailable + ", " + getString(R.string.NM_CardsCustom_LastKnown));
        }
        super.setContentDescription(description);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (spec == null) return;
        if (visible) {
            onUpdateData(false);
        } else {
            dismissMenu();
            releaseRequest();
        }
    }

    @Override protected void onDetachedFromWindow() {
        dismissMenu();
        releaseRequest();
        super.onDetachedFromWindow();
    }

    private void releaseRequest() {
        ++generation;
        pending = forceRequested = false;
        refreshOwner = null;
        removeCallbacks(updateWhenVisible);
        if (handle != null) handle.cancel();
        handle = null;
        if (isLoading()) stopLoading();
    }

    @Override public void updateColors() {
        if (spec == null) return;
        int palette = failed ? spec.palette : spec.paletteFor(value);
        setCardAppearance(UserCardStyle.top(palette), UserCardStyle.bottom(palette),
                isRuleMatched() ? R.drawable.msg_text_check : R.drawable.msg_stats);
    }

    private boolean isRuleMatched() {
        return !failed && !TextUtils.isEmpty(spec.match) && spec.match.equals(value);
    }

    private boolean canAct(BaseFragment owner) {
        return owner != null && getVisibleMenuFragment() == owner && owner.getVisibleDialog() == null
                && InfoCardsConfig.isEnabled() && isCurrentDefinition();
    }

    @Override public void onCardClicked() {
        onCardLongClicked();
    }

    @Override public boolean onCardLongClicked() {
        BaseFragment owner = getVisibleMenuFragment();
        if (!canAct(owner)) return false;
        if (menu != null && menu.isShown()) return true;

        ItemOptions options = ItemOptions.makeOptions(owner, this).setDrawScrim(false);
        menu = options;
        options.add(R.drawable.msg_retry, getString(R.string.Refresh), () -> {
            if (menu != options || pending || !canAct(owner)) return;
            refreshOwner = owner;
            onUpdateData(true);
        });
        options.add(R.drawable.msg_settings, getString(R.string.Settings), () -> {
            if (menu == options && canAct(owner)) owner.presentFragment(new CustomCardEditorActivity(spec.id));
        });
        options.setOnDismiss(() -> clearMenu(options));
        options.setGravity(InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT).show();
        if (options.isShown()) return true;
        clearMenu(options);
        return false;
    }

    private void clearMenu(ItemOptions options) {
        if (menu == options) menu = null;
    }

    private void dismissMenu() {
        ItemOptions options = menu;
        if (options != null) {
            menu = null;
            options.dismiss();
        }
    }
}
