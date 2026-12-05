/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ReplacementSpan;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.utils.proxy.ProxySettings;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.ProxyListActivity;

import app.nimarkogram.messenger.distribution.ClientRelays;
import app.nimarkogram.messenger.utils.UiAnimationClock;

public class ProxyCard extends BaseInfoCard implements NotificationCenter.NotificationCenterDelegate {

    private static final int STATE_CONNECTED = ConnectionsManager.ConnectionStateConnected;
    private static final int STATE_UPDATING = ConnectionsManager.ConnectionStateUpdating;

    private final SpannableString connectingIndicator;
    private boolean motionEnabled;
    private boolean connected;
    private boolean lifecycleAttached;
    private int observedAccount = -1;

    private static final long COALESCE_MS = 250;
    private final Runnable coalescedUpdate = () -> {
        if (lifecycleAttached && isAttachedToWindow()) onUpdateData(true);
    };

    public ProxyCard(Context context, Theme.ResourcesProvider resourcesProvider, int iconRes) {
        super(context, resourcesProvider);
        connectingIndicator = new SpannableString("…");
        connectingIndicator.setSpan(new ConnectingDots(), 0, connectingIndicator.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        textView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        setIcon(iconRes);
        renderState(false);
    }

    @Override
    protected CharSequence describeValue(CharSequence value) {
        return value != null && value == connectingIndicator
                ? LocaleController.getString(connected ? R.string.MenuProxyConnected : R.string.MenuProxyConnecting) : value;
    }

    private final class ConnectingDots extends ReplacementSpan {
        @Override
        public int getSize(Paint paint, CharSequence text, int start, int end, Paint.FontMetricsInt fm) {
            return (int) Math.ceil(paint.measureText("9999\u00a0ms"));
        }

        @Override
        public void draw(Canvas canvas, CharSequence text, int start, int end, float x, int top, int baseline,
                         int bottom, Paint paint) {
            boolean pulse = motionEnabled && !UiAnimationClock.isPaused() && textView.isAttachedToWindow()
                    && textView.isShown() && textView.getWindowVisibility() == View.VISIBLE;
            double phase = pulse ? (UiAnimationClock.now() % 1200L) * (2 * Math.PI / 1200) : 0;
            int alpha = paint.getAlpha();
            float cy = baseline + (paint.ascent() + paint.descent()) * 0.5f;
            float radius = AndroidUtilities.dpf2(1.7f);
            float centerX = x + getSize(paint, text, start, end, null) * 0.5f;
            for (int i = 0; i < 3; i++) {
                float brightness = pulse ? (float) (0.67 + 0.33 * Math.cos(phase - i * (2 * Math.PI / 3))) : 0.8f;
                paint.setAlpha(Math.round(alpha * brightness));
                canvas.drawCircle(centerX + AndroidUtilities.dpf2(6 * (i - 1)), cy, radius, paint);
            }
            paint.setAlpha(alpha);
            if (pulse) textView.postInvalidateOnAnimation();
        }
    }

    @Override
    public int getCardId() {
        return InfoCardType.PROXY.id;
    }

    @Override
    public long getRefreshInterval() {
        SharedConfig.ProxyInfo proxy = SharedConfig.currentProxy;
        return connected && SharedConfig.isProxyEnabled() && proxy != null && displayPing(proxy, UserConfig.selectedAccount) <= 0
                ? 500 : 5000;
    }

    @Override
    protected void onAttachedToWindow() {
        lifecycleAttached = true;
        bindAccountObserver();
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxySettingsChanged);
        NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.proxyCheckDone);
        super.onAttachedToWindow();
    }

    @Override
    protected void onDetachedFromWindow() {
        lifecycleAttached = false;
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.proxySettingsChanged);
        NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.proxyCheckDone);
        if (observedAccount >= 0) {
            NotificationCenter.getInstance(observedAccount)
                    .removeObserver(this, NotificationCenter.didUpdateConnectionState);
            observedAccount = -1;
        }
        AndroidUtilities.cancelRunOnUIThread(coalescedUpdate);
        super.onDetachedFromWindow();
    }

    private void bindAccountObserver() {
        int selected = UserConfig.selectedAccount;
        if (observedAccount == selected) return;
        if (observedAccount >= 0) {
            NotificationCenter.getInstance(observedAccount)
                    .removeObserver(this, NotificationCenter.didUpdateConnectionState);
        }
        observedAccount = selected;
        if (lifecycleAttached) {
            NotificationCenter.getInstance(observedAccount)
                    .addObserver(this, NotificationCenter.didUpdateConnectionState);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        if (id == NotificationCenter.didUpdateConnectionState && account != observedAccount) return;
        if (id == NotificationCenter.proxyCheckDone) {
            if (args.length > 0 && args[0] == SharedConfig.currentProxy) {
                AndroidUtilities.cancelRunOnUIThread(coalescedUpdate);
                onUpdateData(false);
            }
            return;
        }
        if (id == NotificationCenter.proxySettingsChanged
                || id == NotificationCenter.didUpdateConnectionState) {
            AndroidUtilities.cancelRunOnUIThread(coalescedUpdate);
            AndroidUtilities.runOnUIThread(coalescedUpdate, COALESCE_MS);
        }
    }

    @Override
    public void onUpdateData(boolean force) {
        if (!lifecycleAttached || !isAttachedToWindow()) return;
        bindAccountObserver();
        renderState(true);
        markDataUpdated();
    }

    private void renderState(boolean animated) {
        SharedConfig.ProxyInfo proxy = SharedConfig.currentProxy;
        boolean enabled = SharedConfig.isProxyEnabled() && proxy != null;
        final int account = lifecycleAttached ? observedAccount : UserConfig.selectedAccount;
        int connectionState = ConnectionsManager.getInstance(account).getConnectionState();
        boolean isConnected = connectionState == STATE_CONNECTED || connectionState == STATE_UPDATING;

        motionEnabled = SharedConfig.animationsEnabled() && (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? ValueAnimator.areAnimatorsEnabled() : AndroidUtilities.getAnimatorDurationScale() > 0f);
        animated &= motionEnabled;

        boolean wasConnected = connected;
        connected = enabled && isConnected;
        if (connected) {
            setIcon(R.drawable.pill_proxy);
            if (lifecycleAttached) kickProxyCheck(proxy, !wasConnected);
            long measuredPing = displayPing(proxy, account);
            setText(measuredPing > 0 ? measuredPing + "\u00a0ms" : connectingIndicator, animated);
        } else if (enabled) {
            setIcon(R.drawable.pill_proxy_off);
            setText(connectingIndicator, animated);
        } else {
            setIcon(R.drawable.pill_proxy_off);
            setText(LocaleController.getString(R.string.Proxy), animated);
        }
        applyColorMode();
    }

    public static CharSequence liveValueText() {
        SharedConfig.ProxyInfo proxy = SharedConfig.currentProxy;
        boolean enabled = SharedConfig.isProxyEnabled() && proxy != null;
        int connectionState = ConnectionsManager.getInstance(UserConfig.selectedAccount).getConnectionState();
        boolean isConnected = connectionState == STATE_CONNECTED || connectionState == STATE_UPDATING;
        if (enabled && isConnected) {
            long measuredPing = displayPing(proxy, UserConfig.selectedAccount);
            if (measuredPing > 0) {
                return measuredPing + " ms";
            }
            return LocaleController.getString(R.string.MenuProxyConnected);
        } else if (enabled) {
            return LocaleController.getString(R.string.MenuProxyConnecting);
        }
        return null;
    }

    private static boolean isOwnBypass(SharedConfig.ProxyInfo proxy) {
        return ClientRelays.owns(proxy);
    }

    private static long displayPing(SharedConfig.ProxyInfo proxy, int account) {
        return isOwnBypass(proxy) ? ConnectionsManager.native_getCurrentMainPingTime(account) : proxy.ping;
    }

    private void kickProxyCheck(SharedConfig.ProxyInfo proxy, boolean justConnected) {
        if (proxy == null) return;
        final ProxySettings checkedSettings = proxy.getSettings();
        if (checkedSettings == null || !checkedSettings.isValid()) return;
        final int acc = observedAccount;
        if (isOwnBypass(proxy)) {
            return;
        }
        long retryInterval = proxy.ping > 0 ? 120000L : 15000L;
        long age = SystemClock.elapsedRealtime() - proxy.availableCheckTime;
        if (proxy.checking || (!justConnected && proxy.availableCheckTime > 0
                && age >= 0 && age < retryInterval)) {
            return;
        }
        proxy.checking = true;
        ConnectionsManager.getInstance(acc).checkProxy(
                checkedSettings,
                time -> AndroidUtilities.runOnUIThread(() -> {
                    proxy.checking = false;
                    if (!checkedSettings.equals(proxy.getSettings())) return;
                    proxy.availableCheckTime = SystemClock.elapsedRealtime();
                    if (time == -1) {
                        proxy.available = false;
                        proxy.ping = 0;
                    } else {
                        proxy.ping = time;
                        proxy.available = true;
                    }
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyCheckDone, proxy);
                }));
    }

    @Override
    protected int contentColorOverride() {
        return connected ? Theme.getColor(Theme.key_windowBackgroundWhiteGreenText, resourcesProvider) : 0;
    }

    @Override
    public void onCardClicked() {
        try {
            LaunchActivity la = LaunchActivity.instance;
            if (la != null) {
                INavigationLayout layout = la.getActionBarLayout();
                if (layout != null) {
                    layout.presentFragment(new ProxyListActivity());
                    return;
                }
            }
        } catch (Throwable ignore) {
        }
        onUpdateData(true);
    }

    @Override
    public void updateColors() {
        applyColorMode();
    }
}
