/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.view.Gravity;
import java.util.Arrays;
import java.util.HashSet;
import android.content.Context;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BillingController;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.LaunchActivity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.HashMap;
import java.util.Locale;
import app.nimarkogram.messenger.infocards.preferences.InfoCardsPreferencesActivity;

public class CryptoCard extends BaseInfoCard {

    private static final String AUTO = "AUTO";

    private static final String[] TARGET_CURRENCIES = {
            AUTO, "USD", "EUR", "RUB", "GBP", "UAH", "KZT", "PLN", "TRY", "CNY", "JPY", "BYN", "INR"
    };

    private static final class CurrencyInfo {
        final String symbol;
        final boolean suffix;
        CurrencyInfo(String symbol, boolean suffix) {
            this.symbol = symbol;
            this.suffix = suffix;
        }
    }

    private static final HashSet<String> AMBIGUOUS_SYMBOLS =
            new HashSet<>(Arrays.asList("$", "kr", "Fr", "₩"));

    private static final HashMap<String, CurrencyInfo> CURRENCIES = new HashMap<>();
    static {
        CURRENCIES.put("USD", new CurrencyInfo("$", false));
        CURRENCIES.put("EUR", new CurrencyInfo(null, false));
        CURRENCIES.put("RUB", new CurrencyInfo("₽", true));
        CURRENCIES.put("GBP", new CurrencyInfo(null, false));
        CURRENCIES.put("KZT", new CurrencyInfo("₸", true));
        CURRENCIES.put("TRY", new CurrencyInfo("₺", true));
        CURRENCIES.put("UAH", new CurrencyInfo("₴", true));
        CURRENCIES.put("PLN", new CurrencyInfo("zł", true));
        CURRENCIES.put("AED", new CurrencyInfo(null, false));
        CURRENCIES.put("CNY", new CurrencyInfo("CN¥", false));
        CURRENCIES.put("JPY", new CurrencyInfo(null, false));
        CURRENCIES.put("BYN", new CurrencyInfo("Br", true));
        CURRENCIES.put("INR", new CurrencyInfo("₹", false));
    }

    private final int pillId;
    private final String coinKey;
    private final int iconRes;

    private boolean errorState;

    public CryptoCard(Context context, Theme.ResourcesProvider resourcesProvider,
                      int pillId, String coinKeyOrNull, int iconRes) {
        super(context, resourcesProvider);
        setFitTextToChip(true);
        this.pillId = pillId;
        this.coinKey = coinKeyOrNull;
        this.iconRes = iconRes;
        setIcon(iconRes);
        CharSequence cachedValue = liveValueText(pillId);
        if (cachedValue != null) setText(cachedValue, true);
    }

    @Override
    public int getCardId() {
        return pillId;
    }

    @Override
    public long getRefreshInterval() {
        return 90000;
    }

    private String renderedCurrency;

    private static final long WARMUP_MS = 1500;
    private boolean warmupDone;
    private boolean lifecycleAttached;
    private long lifecycleGeneration;
    private InfoCardRates.CallbackHandle ratesCallback;
    private long delayedAt;
    private final Runnable delayedRequest = () -> {
        if (delayedAt != 0 && getWindowVisibility() == VISIBLE) requestRates(errorState);
    };

    private void scheduleRequest(long delay) {
        delayedAt = android.os.SystemClock.elapsedRealtime() + delay;
        armRequest();
    }

    private void armRequest() {
        removeCallbacks(delayedRequest);
        if (delayedAt != 0 && lifecycleAttached && getWindowVisibility() == VISIBLE) {
            postDelayed(delayedRequest, Math.max(0L, delayedAt - android.os.SystemClock.elapsedRealtime()));
        }
    }

    private void cancelRequestTimer() {
        delayedAt = 0;
        removeCallbacks(delayedRequest);
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) armRequest();
        else removeCallbacks(delayedRequest);
    }

    @Override
    protected void onAttachedToWindow() {
        lifecycleAttached = true;
        lifecycleGeneration++;
        super.onAttachedToWindow();
        String currency = resolveCardCurrency(getCardId(), InfoCardsConfig.getTargetCurrency(getCardId()));
        if (InfoCardRates.hasCached() && !currency.equals(renderedCurrency)) {
            render();
        }
    }

    @Override
    public void onUpdateData(boolean force) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        if (InfoCardRates.hasCached()) {
            render();
            requestRates(force);
            return;
        }
        startLoading();
        if (!warmupDone && !force) {
            warmupDone = true;
            scheduleRequest(WARMUP_MS);
        } else {
            requestRates(force);
        }
    }

    private void requestRates(boolean force) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        if (getWindowVisibility() != VISIBLE) {
            if (delayedAt == 0 && ratesCallback == null) scheduleRequest(0);
            return;
        }
        cancelRequestTimer();
        if (ratesCallback != null) ratesCallback.cancel();
        final long generation = lifecycleGeneration;
        ratesCallback = InfoCardRates.fetchWeak(force, () -> {
            if (lifecycleAttached && generation == lifecycleGeneration && isAttachedToWindow()) {
                ratesCallback = null;
                render();
            }
        });
    }

    private void render() {
        if (!InfoCardRates.hasCached()) {
            setErrorState();
            return;
        }
        errorState = false;
        cancelRequestTimer();
        retryAttempt = 0;
        setIcon(iconRes);
        String ccy = resolveCardCurrency(getCardId(), InfoCardsConfig.getTargetCurrency(getCardId()));
        double value;
        if (coinKey == null) {
            value = InfoCardRates.fiatRate(ccy);
        } else {
            value = InfoCardRates.coinInFiat(coinKey, ccy);
        }
        renderedCurrency = ccy;
        setText(format(value, ccy), true);
        stopLoading();
        markDataUpdated();
    }

    private static final long RETRY_BASE_MS = 1500;
    private static final long RETRY_MAX_MS = 60_000;
    private static final int RETRY_SHOW_AFTER = 3;
    private int retryAttempt = 0;
    private void setErrorState() {
        errorState = true;
        if (retryAttempt < RETRY_SHOW_AFTER) {
            startLoading();
        } else {
            setIcon(R.drawable.msg_retry);
            setText(LocaleController.getString(R.string.Retry), true);
            stopLoading();
        }
        long delay = Math.min(RETRY_MAX_MS, RETRY_BASE_MS << Math.min(retryAttempt, 16));
        scheduleRequest(delay);
        retryAttempt++;
    }

    @Override
    protected void onDetachedFromWindow() {
        lifecycleAttached = false;
        lifecycleGeneration++;
        cancelRequestTimer();
        if (ratesCallback != null) {
            ratesCallback.cancel();
            ratesCallback = null;
        }
        super.onDetachedFromWindow();
    }

    private static String format(double value, String ccy) {
        String iso = ccy == null ? "USD" : ccy.trim().toUpperCase(Locale.ROOT);

        int exp = Math.max(0, BillingController.getInstance().getCurrencyExp(iso));
        BigDecimal scaled = BigDecimal.valueOf(value).setScale(exp, RoundingMode.HALF_UP);
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.US);
        nf.setGroupingUsed(true);
        nf.setMinimumFractionDigits(exp);
        nf.setMaximumFractionDigits(exp);
        String amount = nf.format(scaled);

        CurrencyInfo info = CURRENCIES.get(iso);
        String symbol = info != null ? info.symbol : null;
        boolean custom = symbol != null;
        if (!custom) {
            try {
                symbol = Currency.getInstance(iso).getSymbol(Locale.US);
            } catch (Exception ignore) {
            }
        }

        if (symbol != null && !symbol.isEmpty() && !symbol.equalsIgnoreCase(iso)) {
            if (!custom && AMBIGUOUS_SYMBOLS.contains(symbol)) {
                return amount + " " + iso;
            }
            if (info == null || !info.suffix) {
                return symbol + amount;
            }
            return amount + " " + symbol;
        }
        return amount + " " + iso;
    }

    @Override
    protected boolean isBranded() {
        return true;
    }

    @Override
    public void onCardClicked() {
        if (errorState) {
            onUpdateData(true);
        } else {
            onCardLongClicked();
        }
    }

    @Override
    public boolean onCardLongClicked() {
        BaseFragment fragment = getCurrentFragment();
        if (fragment == null) {
            return false;
        }
        final String stored = InfoCardsConfig.getTargetCurrency(getCardId());
        final ItemOptions options = ItemOptions.makeOptions(fragment, this).setDrawScrim(false);
        options.add(R.drawable.msg_language, menuCurrencyLabel(stored),
                () -> AndroidUtilities.runOnUIThread(this::showCurrencyPicker));
        options.addGap();
        options.add(R.drawable.msg_retry, LocaleController.getString(R.string.Refresh), () -> onUpdateData(true));
        options.add(R.drawable.msg_settings, LocaleController.getString(R.string.Settings),
                () -> fragment.presentFragment(new InfoCardsPreferencesActivity()));
        options.setGravity(InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT)
                .show();
        return true;
    }

    private void showCurrencyPicker() {
        BaseFragment fragment = getCurrentFragment();
        if (fragment == null) return;
        final String stored = InfoCardsConfig.getTargetCurrency(getCardId());
        final ItemOptions picker = ItemOptions.makeOptions(fragment, this).setDrawScrim(false);
        for (final String ccy : TARGET_CURRENCIES) {
            if (!InfoCardsConfig.isTargetCurrencyAllowed(getCardId(), ccy)) continue;
            picker.addChecked(ccy.equalsIgnoreCase(stored), currencyLabel(ccy), () -> {
                if (!ccy.equalsIgnoreCase(stored)) {
                    InfoCardsConfig.setTargetCurrency(getCardId(), ccy);
                }
            });
        }
        picker.setGravity(InfoCardsConfig.isOnLeft() ? Gravity.LEFT : Gravity.RIGHT)
                .setMaxHeight(AndroidUtilities.dp(320))
                .show();
    }

    public static CharSequence liveValueText(int cardId) {
        if (!InfoCardRates.hasCached()) return null;
        final String coin;
        if (cardId == InfoCardType.TON.id) coin = "ton";
        else coin = null;
        String ccy = resolveCardCurrency(cardId, InfoCardsConfig.getTargetCurrency(cardId));
        double value = coin != null ? InfoCardRates.coinInFiat(coin, ccy) : InfoCardRates.fiatRate(ccy);
        if (Double.isNaN(value) || value <= 0) return null;
        return format(value, ccy);
    }

    private static String resolveCurrency(String stored) {
        String sel = stored == null ? AUTO : stored.trim().toUpperCase(Locale.ROOT);
        if (AUTO.equals(sel)) {
            try {
                String local = Currency.getInstance(Locale.getDefault()).getCurrencyCode();
                if (local != null && isValidCurrency(local)) {
                    return local.toUpperCase(Locale.ROOT);
                }
            } catch (Throwable ignore) {
            }
            return "USD";
        }
        return isValidCurrency(sel) ? sel : "USD";
    }
    private static String resolveCardCurrency(int cardId, String stored) {
        String resolved = resolveCurrency(stored);
        return InfoCardsConfig.isTargetCurrencyAllowed(cardId, resolved) ? resolved : "EUR";
    }

    private static boolean isValidCurrency(String iso) {
        try {
            Currency.getInstance(iso.toUpperCase(Locale.ROOT));
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private CharSequence menuCurrencyLabel(String stored) {
        if (stored == null || AUTO.equalsIgnoreCase(stored)) {
            return LocaleController.getString(R.string.QualityAuto) + " · " + resolveCardCurrency(getCardId(), AUTO);
        }
        return currencyLabel(stored);
    }

    private static CharSequence currencyLabel(String ccy) {
        if (ccy == null) {
            return "USD";
        }
        if (AUTO.equalsIgnoreCase(ccy)) {
            return LocaleController.getString(R.string.QualityAuto);
        }
        String iso = ccy.trim().toUpperCase(Locale.ROOT);
        CurrencyInfo info = CURRENCIES.get(iso);
        String symbol = info != null ? info.symbol : null;
        if (symbol == null) {
            try {
                symbol = Currency.getInstance(iso).getSymbol(Locale.US);
            } catch (Exception ignore) {
            }
        }
        if (symbol != null && !symbol.isEmpty() && !symbol.equalsIgnoreCase(iso)) {
            return symbol + " — " + iso;
        }
        return iso;
    }

    private static BaseFragment getCurrentFragment() {
        try {
            LaunchActivity la = LaunchActivity.instance;
            if (la != null) {
                INavigationLayout layout = la.getActionBarLayout();
                if (layout != null) {
                    return layout.getLastFragment();
                }
            }
        } catch (Throwable ignore) {
        }
        return null;
    }

    @Override
    public void updateColors() {
        setTextColor(0xffffffff);
    }
}
