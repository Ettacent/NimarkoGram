package org.telegram.messenger.simbinding;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;

final class SimBindDiagnostics {

    static final String TRIGGER_FOREGROUND = "foreground";
    static final String TRIGGER_RESUME = "resume";
    static final String TRIGGER_SUBSCRIPTION_CHANGED = "subscription_changed";
    static final String TRIGGER_BACKGROUND = "background";
    static final String TRIGGER_BIND = "bind";
    static final String TRIGGER_RECOVERY = "recovery";
    static final String TRIGGER_LOGIN = "login";
    static final String TRIGGER_LOGOUT = "logout";

    private static final int MAX_EVENTS = 20;
    private static final long MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000;
    private static final int RETRY_INTERVAL = 60;
    private static final long LOGOUT_DEADLINE_MS = 5_000;
    private static final long BATCH_MAX_AGE_MS = 24L * 60 * 60 * 1000;

    private static final class Entry {
        final long storedAt;
        final TLGen_InputSimBindDiagnosticEvent event;

        Entry(long storedAt, TLGen_InputSimBindDiagnosticEvent event) {
            this.storedAt = storedAt;
            this.event = event;
        }
    }

    private final int account;
    private final ArrayList<Entry> queue = new ArrayList<>();
    private boolean loaded;
    private boolean uploading;
    private int retryAt;
    private int floodUntil;
    private boolean loggingOut;
    private boolean flushRequested;
    private TLGen_InputSimBindDiagnosticEvent pendingLogin;

    SimBindDiagnostics(int account) {
        this.account = account;
    }

    boolean isEnabled() {
        return MessagesController.getInstance(account).config.simBindDiagnostics.get();
    }

    static String newId() {
        return String.format(Locale.US, "%016x", Utilities.random.nextLong());
    }

    void add(TLGen_InputSimBindDiagnosticEvent event) {
        if (loggingOut || !isEnabled()) {
            return;
        }
        enqueue(event);
        upload();
    }

    private static boolean isSignificant(String trigger) {
        return !TRIGGER_FOREGROUND.equals(trigger) && !TRIGGER_RESUME.equals(trigger) && !TRIGGER_BACKGROUND.equals(trigger);
    }

    void setPendingLogin(TLGen_InputSimBindDiagnosticEvent event) {
        pendingLogin = event;
    }

    void onConfigChanged() {
        if (loggingOut) {
            return;
        }
        if (isEnabled()) {
            if (pendingLogin != null) {
                enqueue(pendingLogin);
                pendingLogin = null;
            }
            upload();
        } else {
            pendingLogin = null;
            ensureLoaded();
            if (!queue.isEmpty()) {
                clearQueue();
            }
        }
    }

    void onTick() {
        if (loaded && queue.isEmpty()) {
            return;
        }
        upload();
    }

    void beforeLogout(boolean enabled, TLGen_InputSimBindDiagnosticEvent event, Runnable proceed) {
        if (!enabled) {
            clearQueue();
            proceed.run();
            return;
        }
        loggingOut = true;
        enqueue(event);
        final boolean[] done = new boolean[1];
        final Runnable finish = () -> {
            if (done[0]) {
                return;
            }
            done[0] = true;
            loggingOut = false;
            clearQueue();
            proceed.run();
        };
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (now < floodUntil || !send(finish)) {
            finish.run();
            return;
        }
        Utilities.stageQueue.postRunnable(finish, LOGOUT_DEADLINE_MS);
    }

    void cleanup() {
        pendingLogin = null;
        retryAt = floodUntil = 0;
        if (!loggingOut) {
            clearQueue();
        }
    }


    private SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("simbind_diag" + account, Context.MODE_PRIVATE);
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        flushRequested = prefs().getBoolean("flush", false);
        final String stored = prefs().getString("queue", null);
        if (stored == null) {
            return;
        }
        SerializedData data = null;
        try {
            data = new SerializedData(Base64.decode(stored, Base64.DEFAULT));
            final int count = data.readInt32(true);
            for (int i = 0; i < count; i++) {
                final long storedAt = data.readInt64(true);
                final TLGen_InputSimBindDiagnosticEvent event = TLGen_InputSimBindDiagnosticEvent.TLdeserialize(data, data.readInt32(true), true);
                if (event != null) {
                    queue.add(new Entry(storedAt, event));
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
            queue.clear();
        } finally {
            if (data != null) {
                data.cleanup();
            }
        }
        dropExpired();
    }

    private void save() {
        if (queue.isEmpty()) {
            flushRequested = false;
            prefs().edit().remove("queue").remove("flush").apply();
            return;
        }
        final SerializedData data = new SerializedData();
        data.writeInt32(queue.size());
        for (Entry entry : queue) {
            data.writeInt64(entry.storedAt);
            entry.event.serializeToStream(data);
        }
        prefs().edit().putString("queue", Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).putBoolean("flush", flushRequested).apply();
        data.cleanup();
    }

    private void enqueue(TLGen_InputSimBindDiagnosticEvent event) {
        ensureLoaded();
        dropExpired();
        queue.add(new Entry(System.currentTimeMillis(), event));
        while (queue.size() > MAX_EVENTS) {
            queue.remove(0);
        }
        if (isSignificant(event.trigger)) {
            flushRequested = true;
        }
        save();
        log("queued " + event.trigger + (event.ui_event != null ? "/" + event.ui_event : "") + (event.reason != null ? " reason=" + event.reason : "") + ", pending " + queue.size());
    }

    private void dropExpired() {
        final long now = System.currentTimeMillis();
        for (int i = queue.size() - 1; i >= 0; i--) {
            final long age = now - queue.get(i).storedAt;
            if (age > MAX_AGE_MS || age < -MAX_AGE_MS) {
                queue.remove(i);
            }
        }
    }

    private void clearQueue() {
        queue.clear();
        flushRequested = false;
        loaded = true;
        prefs().edit().remove("queue").remove("flush").apply();
    }



    private void upload() {
        if (uploading || loggingOut || !isEnabled()) {
            return;
        }
        ensureLoaded();
        if (queue.isEmpty()) {
            return;
        }
        final int now = ConnectionsManager.getInstance(account).getCurrentTime();
        if (now < floodUntil || now < retryAt) {
            return;
        }
        if (!flushRequested && queue.size() < MAX_EVENTS && System.currentTimeMillis() - queue.get(0).storedAt < BATCH_MAX_AGE_MS) {
            return;
        }
        send(null);
    }

    private boolean send(Runnable after) {
        dropExpired();
        if (queue.isEmpty()) {
            return false;
        }
        final TLMethod_account_reportSimBindDiagnostics req = new TLMethod_account_reportSimBindDiagnostics();
        final HashSet<String> offered = new HashSet<>();
        for (int i = 0; i < queue.size() && i < MAX_EVENTS; i++) {
            req.events.add(queue.get(i).event);
            offered.add(queue.get(i).event.event_id);
        }
        uploading = true;
        log("upload " + req.events.size());
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> Utilities.stageQueue.postRunnable(() -> {
            uploading = false;
            final int now = ConnectionsManager.getInstance(account).getCurrentTime();
            boolean drop = false;
            if (response instanceof TLGen_Updates) {
                drop = true;
                retryAt = 0;
                MessagesController.getInstance(account).processUpdates((TLGen_Updates) response, false);
            } else if (error != null) {
                log("upload error " + error.text);
                if (error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                    floodUntil = now + Math.max(RETRY_INTERVAL, Utilities.parseInt(error.text));
                } else if ("SIM_BIND_DIAGNOSTICS_INVALID".equals(error.text)) {
                    drop = true;
                } else {
                    retryAt = now + RETRY_INTERVAL;
                }
            }
            if (drop && !loggingOut) {
                flushRequested = false;
                for (int i = queue.size() - 1; i >= 0; i--) {
                    if (offered.contains(queue.get(i).event.event_id)) {
                        queue.remove(i);
                    } else if (isSignificant(queue.get(i).event.trigger)) {
                        flushRequested = true;
                    }
                }
                save();
            }
            if (after != null) {
                after.run();
            } else if (drop) {
                upload();
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
        return true;
    }


    private static final String[] OUTCOME_CODES = { "AUTH_KEY_UNREGISTERED", "SESSION_REVOKED", "USER_DEACTIVATED", "BAD_REQUEST", "UNAUTHORIZED", "INTERNAL" };

    static String outcomeOf(TLRPC.TL_error error) {
        if (error == null || error.text == null) {
            return null;
        }
        final String code = error.text;
        boolean kept = code.matches("FLOOD_WAIT_[0-9]{1,9}") || code.matches("(SIM_BIND|PHONE_CODE)_[A-Z0-9_]{1,25}");
        for (int i = 0; !kept && i < OUTCOME_CODES.length; i++) {
            kept = OUTCOME_CODES[i].equals(code);
        }
        return kept ? "error:" + code : "other";
    }

    private void log(String s) {
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("simbind" + account + " diag: " + s);
        }
    }
}
