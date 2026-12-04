/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.infocards.custom;

import android.content.pm.ActivityInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.MainThread;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import app.nimarkogram.messenger.notifications.InAppNotifications;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;

final class CardDraftHandoff extends ViewModel implements NotificationCenter.NotificationCenterDelegate {
    private static final long TTL_MS = 120_000L;
    private static final int MAX_FIELD_LENGTH = 4096;
    private static final ViewModelProvider.Factory FACTORY = new ViewModelProvider.Factory() {
        @Override
        public <T extends ViewModel> T create(Class<T> modelClass) {
            return modelClass.cast(new CardDraftHandoff());
        }
    };

    static final class Draft {
        final UserCard raw;
        final String page;

        private Draft(UserCard source, String page) {
            raw = new UserCard(0, source.title, source.url, source.path, source.suffix,
                    source.palette, source.match, source.matchPalette, null);
            this.page = page;
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::discard;
    private Draft pending;
    private int account;
    private long uid;
    private long session;
    private float fontScale;
    private long expiresAt;

    private static CardDraftHandoff forHost(FragmentActivity host) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            throw new IllegalStateException("Card draft handoff requires the main thread");
        }
        return new ViewModelProvider(host.getViewModelStore(), FACTORY).get(CardDraftHandoff.class);
    }

    @MainThread
    static void offer(FragmentActivity host, int account, long uid, long session,
                      float oldFontScale, UserCard raw, String page) {
        CardDraftHandoff holder = forHost(host);
        holder.discard();
        int changes = host.getChangingConfigurations();
        if (!host.isChangingConfigurations() || host.isFinishing()
                || (changes != 0 && (changes & ActivityInfo.CONFIG_FONT_SCALE) == 0)
                || !validScale(oldFontScale) || !current(account, uid, session)
                || raw == null || raw.id != 0 || !validPage(page)
                || !bounded(raw.title) || !bounded(raw.url) || !bounded(raw.path)
                || !bounded(raw.suffix) || !bounded(raw.match)
                || raw.palette < 0 || raw.palette > 4 || raw.matchPalette < 0 || raw.matchPalette > 4) {
            return;
        }

        holder.account = account;
        holder.uid = uid;
        holder.session = session;
        holder.fontScale = oldFontScale;
        holder.expiresAt = SystemClock.elapsedRealtime() + TTL_MS;
        holder.pending = new Draft(raw, page);
        NotificationCenter center = NotificationCenter.getGlobalInstance();
        center.addWeakObserver(holder, NotificationCenter.activeAccountChanged);
        center.addWeakObserver(holder, NotificationCenter.screenStateChanged);
        center.addWeakObserver(holder, NotificationCenter.didSetPasscode);
        center.addWeakObserver(holder, NotificationCenter.passcodeDismissed);
        holder.handler.postDelayed(holder.expire, TTL_MS);
    }

    @MainThread
    static Draft take(FragmentActivity host, int account, long uid, long session, float newFontScale) {
        CardDraftHandoff holder = forHost(host);
        Draft draft = holder.pending;
        if (draft == null) return null;
        boolean accept = !host.isChangingConfigurations() && !host.isFinishing() && !host.isDestroyed()
                && holder.account == account && holder.uid == uid && holder.session == session
                && SystemClock.elapsedRealtime() < holder.expiresAt
                && validScale(newFontScale) && newFontScale != holder.fontScale
                && newFontScale == host.getResources().getConfiguration().fontScale
                && current(account, uid, session);
        holder.discard();
        return accept ? draft : null;
    }

    @MainThread
    static void clear(FragmentActivity host) {
        forHost(host).discard();
    }

    private static boolean current(int account, long uid, long session) {
        return account == UserConfig.selectedAccount && InAppNotifications.isCurrent(account, uid, session)
                && !SharedConfig.appLocked && !SharedConfig.isWaitingForPasscodeEnter
                && !AndroidUtilities.needShowPasscode();
    }

    private static boolean validScale(float scale) {
        return scale > 0f && scale <= Float.MAX_VALUE;
    }

    private static boolean validPage(String page) {
        return "MAIN".equals(page) || "SOURCE".equals(page) || "UNIT".equals(page) || "RULE".equals(page);
    }

    private static boolean bounded(String field) {
        return field != null && field.length() <= MAX_FIELD_LENGTH;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        discard();
    }

    private void discard() {
        if (pending == null) return;
        pending = null;
        handler.removeCallbacks(expire);
        NotificationCenter center = NotificationCenter.getGlobalInstance();
        center.removeObserver(this, NotificationCenter.activeAccountChanged);
        center.removeObserver(this, NotificationCenter.screenStateChanged);
        center.removeObserver(this, NotificationCenter.didSetPasscode);
        center.removeObserver(this, NotificationCenter.passcodeDismissed);
    }

    @Override
    protected void onCleared() {
        discard();
    }
}
