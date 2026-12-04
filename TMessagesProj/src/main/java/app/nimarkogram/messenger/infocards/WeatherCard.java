/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.Manifest;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.location.Location;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.AbsoluteSizeSpan;
import android.view.View;

import androidx.core.content.ContextCompat;

import app.nimarkogram.messenger.utils.UiAnimationClock;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Stories.recorder.Weather;

import java.lang.ref.WeakReference;
import java.util.Objects;

public class WeatherCard extends BaseInfoCard implements NotificationCenter.NotificationCenterDelegate {

    private static final String PLACEHOLDER = "—";
    private static final long REFRESH_INTERVAL_MS = 30 * 60 * 1000;
    private static AbsoluteSizeSpan weatherEmojiSize;
    private static CachedWeather cachedWeather;
    private static long nextRequestId;

    private record WeatherScope(int account, long owner, int loginTime, String source) {
        static WeatherScope current() {
            int account = UserConfig.selectedAccount;
            UserConfig user = UserConfig.getInstance(account);
            return new WeatherScope(account, user.getClientUserId(), user.loginTime,
                    InfoCardsConfig.getCustomWeatherLocation());
        }

        boolean isCurrent() {
            UserConfig user = UserConfig.getInstance(account);
            return owner != 0 && account == UserConfig.selectedAccount && user.isClientActivated()
                    && user.getClientUserId() == owner && user.loginTime == loginTime
                    && Objects.equals(source, InfoCardsConfig.getCustomWeatherLocation());
        }

        String locationKey(double lat, double lng) {
            if (Double.isNaN(lat) || Double.isInfinite(lat) || Math.abs(lat) > 90
                    || Double.isNaN(lng) || Double.isInfinite(lng) || Math.abs(lng) > 180) return null;
            return account + ":" + owner + ":" + Math.round(lat * 1000) + ":" + Math.round(lng * 1000);
        }
    }

    private static final class CachedWeather {
        final WeatherScope scope;
        final String locationKey;
        final Weather.State state;
        final long requestId;
        final long updatedAtMs = SystemClock.elapsedRealtime();

        CachedWeather(WeatherRequest request, Weather.State state) {
            scope = request.scope;
            locationKey = request.locationKey;
            requestId = request.id;
            this.state = state;
        }
    }

    private static final class WeatherRequest {
        final WeatherScope scope;
        final boolean userInitiated;
        boolean awaitingPermission;
        final long id = ++nextRequestId;
        String locationKey;
        Runnable cancel;

        WeatherRequest(WeatherScope scope, boolean userInitiated, boolean awaitingPermission) {
            this.scope = scope;
            this.userInitiated = userInitiated;
            this.awaitingPermission = awaitingPermission;
        }
    }

    private static CachedWeather currentCache(WeatherScope scope, boolean pinned) {
        CachedWeather value = cachedWeather;
        return value != null && scope.equals(value.scope) && scope.isCurrent()
                && value.locationKey != null && (pinned || hasLocationPermission()) ? value : null;
    }

    private static Weather.State currentWeather() {
        WeatherScope scope = WeatherScope.current();
        CachedWeather value = currentCache(scope, customLocation(scope.source) != null);
        return value == null ? null : value.state;
    }

    private boolean lifecycleAttached;
    private boolean hasPaintedValue;
    private WeatherRequest pendingRequest;
    private CharSequence animatedWeatherValue;

    public WeatherCard(Context context, Theme.ResourcesProvider resourcesProvider, int iconRes) {
        super(context, resourcesProvider);
        textView.setScaleProperty(0f);
        setIconVisible(false);
        Weather.State cached = currentWeather();
        if (cached != null) {
            setText(renderCardValue(cached), false);
        } else {
            setText(PLACEHOLDER, false);
        }
    }

    @Override
    public int getCardId() {
        return InfoCardType.WEATHER.id;
    }

    @Override
    public long getRefreshInterval() {
        return REFRESH_INTERVAL_MS;
    }

    @Override
    protected void onAttachedToWindow() {
        lifecycleAttached = true;
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.activeAccountChanged);
        boolean updatesOnAttach = isRefreshDue();
        super.onAttachedToWindow();
        if (!updatesOnAttach) onUpdateData(false);
    }

    @Override
    public void onUpdateData(boolean force) {
        updateWeather(force, false);
    }

    private void updateWeather(boolean force, boolean userInitiated) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        WeatherScope scope = WeatherScope.current();
        double[] custom = customLocation(scope.source);
        boolean hasLocation = custom != null || hasLocationPermission();
        if (!hasLocation) clearUnpermittedCache(scope);
        if (pendingRequest != null && scope.equals(pendingRequest.scope)
                && (hasLocation || pendingRequest.awaitingPermission)
                && (!userInitiated || pendingRequest.userInitiated)) {
            if (hasLocation) pendingRequest.awaitingPermission = false;
            return;
        }
        cancelRequest();

        if (!hasLocation) {
            showGrantState();
            if (!userInitiated) return;
        } else {
            showWeatherState();
        }
        CachedWeather cached = currentCache(scope, custom != null);
        if (hasLocation) displayWeather(cached, false);
        if (!scope.isCurrent() || (!force && cached != null
                && SystemClock.elapsedRealtime() - cached.updatedAtMs < REFRESH_INTERVAL_MS)) return;

        WeatherRequest request = new WeatherRequest(scope, userInitiated, !hasLocation);
        if (custom != null) request.locationKey = scope.locationKey(custom[0], custom[1]);
        pendingRequest = request;

        WeakReference<WeatherCard> cardRef = new WeakReference<>(this);
        Utilities.Callback<Weather.State> callback = state -> {
            WeatherCard card = cardRef.get();
            if (card != null) card.onFetched(request, state);
        };
        Runnable cancel = custom != null
                ? Weather.fetch(custom[0], custom[1], callback)
                : Weather.fetchCancellable(userInitiated, callback, location -> {
                    WeatherCard card = cardRef.get();
                    if (card != null) card.onLocated(request, location);
                });
        if (pendingRequest == request) {
            request.cancel = cancel;
        } else if (cancel != null) {
            cancel.run();
        }
    }

    private boolean accepts(WeatherRequest request) {
        return lifecycleAttached && isAttachedToWindow() && pendingRequest == request && request.scope.isCurrent();
    }

    private void onLocated(WeatherRequest request, Location location) {
        if (!accepts(request) || location == null || !hasLocationPermission()) return;
        request.awaitingPermission = false;
        request.locationKey = request.scope.locationKey(location.getLatitude(), location.getLongitude());
    }

    private void onFetched(WeatherRequest request, Weather.State state) {
        if (!accepts(request)) return;
        pendingRequest = null;
        request.cancel = null;
        WeatherScope scope = request.scope;
        boolean pinned = customLocation(scope.source) != null;
        if (!pinned && !hasLocationPermission()) {
            clearUnpermittedCache(scope);
            showGrantState();
            return;
        }
        showWeatherState();
        CachedWeather cached = currentCache(scope, pinned);
        String resultKey = state == null ? null : scope.locationKey(state.lat, state.lng);
        boolean publish = resultKey != null && resultKey.equals(request.locationKey)
                && (cached == null || request.id > cached.requestId);
        if (publish) {
            cached = cachedWeather = new CachedWeather(request, state);
            markDataUpdated();
        }
        displayWeather(cached, publish);
    }

    private static void clearUnpermittedCache(WeatherScope scope) {
        if (cachedWeather != null && scope.equals(cachedWeather.scope)) cachedWeather = null;
    }

    private void displayWeather(CachedWeather cached, boolean published) {
        CharSequence value = cached == null ? PLACEHOLDER : renderCardValue(cached.state);
        displayValue(value, published && !PLACEHOLDER.contentEquals(value));
    }

    private void displayValue(CharSequence value, boolean changedByFetch) {
        if (changedByFetch) {
            animatedWeatherValue = value;
        } else if (!TextUtils.equals(animatedWeatherValue, value)) {
            animatedWeatherValue = null;
        }
        setText(value, animatedWeatherValue != null);
    }

    @Override
    protected void setText(CharSequence text, boolean animated) {
        boolean animate = animated && canAnimateWeatherValue(text);
        CharSequence displayed = textView.getText();
        boolean firstReading = animate && (TextUtils.equals(displayed, PLACEHOLDER)
                || TextUtils.equals(displayed, LocaleController.getString(R.string.NM_CARDS_NameWeather)));
        super.setText(text, animate, firstReading);
        if (TextUtils.equals(textView.getText(), text)) animatedWeatherValue = null;
    }

    private boolean canAnimateWeatherValue(CharSequence value) {
        return hasPaintedValue && value != null && TextUtils.equals(animatedWeatherValue, value)
                && !TextUtils.equals(textView.getText(), value) && SharedConfig.animationsEnabled()
                && isValueVisible()
                && (Build.VERSION.SDK_INT >= 26 ? ValueAnimator.areAnimatorsEnabled()
                        : AndroidUtilities.getAnimatorDurationScale() > 0f);
    }

    @Override
    protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (!hasPaintedValue && isValueVisible()) hasPaintedValue = true;
    }

    private boolean isValueVisible() {
        if (getWindowVisibility() != VISIBLE || !isShown()) return false;
        for (View view = this; view != null;
                view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getAlpha() <= 0f) return false;
        }
        return true;
    }

    @Override
    boolean shouldDeferCarouselData() {
        return hasPaintedValue && super.shouldDeferCarouselData();
    }

    @Override
    void suspendForWarmResume() {
        if (hasPaintedValue) super.suspendForWarmResume();
    }

    @Override
    void resumeWarmValue() {
        if (isWarmResumePending() && !UiAnimationClock.isPaused()
                && !canAnimateWeatherValue(animatedWeatherValue)) {
            validateWarmResumeIdentity();
            if (isWarmResumePending()) finishResizeAnimation();
        } else {
            super.resumeWarmValue();
        }
    }

    private void cancelRequest() {
        WeatherRequest request = pendingRequest;
        pendingRequest = null;
        if (request != null && request.cancel != null) {
            Runnable cancel = request.cancel;
            request.cancel = null;
            cancel.run();
        }
    }

    private void showWeatherState() {
        setIconVisible(false);
    }

    private void showGrantState() {
        setIcon(R.drawable.msg_location_solar);   // setIcon also makes the icon slot visible
        displayValue(LocaleController.getString(R.string.NM_CARDS_NameWeather), false);
        setContentDescription(LocaleController.getString(R.string.NM_CARDS_NameWeather) + ": "
                + LocaleController.getString(R.string.NM_CARDS_GrantLocation));
    }

    public static CharSequence liveValueText() {
        Weather.State cached = currentWeather();
        return cached != null ? render(cached) : null;
    }

    private static String render(Weather.State state) {
        String emoji = state.getEmoji();
        String temp = state.getTemperature();
        if (temp == null || temp.isEmpty()) return PLACEHOLDER;
        if (emoji == null || emoji.isEmpty()) return temp;
        return emoji + " " + temp;
    }

    private static CharSequence renderCardValue(Weather.State state) {
        String value = render(state);
        String emoji = state.getEmoji();
        if (PLACEHOLDER.equals(value) || emoji == null || emoji.isEmpty()) return value;
        int size = AndroidUtilities.dp(16);
        if (weatherEmojiSize == null || weatherEmojiSize.getSize() != size) {
            weatherEmojiSize = new AbsoluteSizeSpan(size);
        }
        SpannableString result = new SpannableString(value);
        result.setSpan(weatherEmojiSize, 0, emoji.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }
    private static boolean hasLocationPermission() {
        Context ctx = ApplicationLoader.applicationContext;
        if (ctx == null) return false;
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static double[] customLocation(String json) {
        if (json == null || json.isEmpty()) return null;
        try {
            JSONObject o = new JSONObject(json);
            if (o.has("lat") && o.has("lng")) {
                return new double[]{o.getDouble("lat"), o.getDouble("lng")};
            }
        } catch (Throwable ignore) {
        }
        return null;
    }

    @Override
    public void onCardClicked() {
        updateWeather(true, true);
    }
    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.activeAccountChanged) {
            cancelRequest();
            onUpdateData(false);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        lifecycleAttached = false;
        hasPaintedValue = false;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.activeAccountChanged);
        cancelRequest();
        super.onDetachedFromWindow();
    }

    @Override
    public void updateColors() {
        setTextColor(0xffffffff);
    }
}
