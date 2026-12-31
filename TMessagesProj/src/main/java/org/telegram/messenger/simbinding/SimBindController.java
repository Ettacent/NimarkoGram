package org.telegram.messenger.simbinding;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.SystemClock;
import android.telephony.SubscriptionManager;
import android.text.TextUtils;
import android.util.Base64;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BaseController;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.SmsReceiver;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;

public class SimBindController extends BaseController {

    public static final String ERROR_REQUIRED = "SIM_BIND_REQUIRED";
    public static final String ERROR_LIMITED = "SIM_BIND_LIMITED";
    public static final String ERROR_STRONG_PRIMARY = "SIM_BIND_STRONG_PRIMARY_EXISTS";

    public static final int PROMPT_PERMISSION = 0;
    public static final int PROMPT_BIND = 1;

    public static final String BIND_OK = "ok";
    public static final String BIND_FALLBACK = "fallback";
    public static final String BIND_STRONG_PRIMARY = "strong_primary";

    private static final String TRIGGER_DAILY = "daily";
    private static final String TRIGGER_LAUNCH = "launch";
    private static final String TRIGGER_RESUME = "resume";
    private static final String TRIGGER_SUBSCRIPTION_CHANGED = "subscription_changed";
    private static final String TRIGGER_PUSH = "push";
    private static final String TRIGGER_BIND = "bind";
    private static final String TRIGGER_RECOVERY = "recovery";
    private static final String TRIGGER_PERMISSION_RESULT = "permission_result";
    private static final String TRIGGER_LOGIN = "login";

    private static final int REPORT_MIN_INTERVAL = 3 * 60;
    private static final int RETRY_INTERVAL = 60;
    private static final long SIM_DEBOUNCE_MS = 5_000;
    private static final int TRANSITIONAL_RETRIES = 6;
    private static final int OUTBOX_MAX = 8;

    private static final SimBindController[] Instance = new SimBindController[UserConfig.MAX_ACCOUNT_COUNT];

    public static SimBindController getInstance(int num) {
        SimBindController local = Instance[num];
        if (local == null) {
            synchronized (SimBindController.class) {
                local = Instance[num];
                if (local == null) {
                    Instance[num] = local = new SimBindController(num);
                }
            }
        }
        return local;
    }

    public static boolean isFrozen(int account) {
        return getInstance(account).frozen;
    }

    private volatile boolean frozen;
    private boolean confirmingRequired;
    private volatile TLGen_account_SimBindState state;

    private int anchorSubId = -1;
    private long seq;
    private final ArrayList<TLGen_InputSimStatus> outbox = new ArrayList<>();
    private int lastReportTime;
    private String lastReportKey;
    private int handledNextCheck;
    private int floodUntil;
    private int retryAt;

    private boolean launched;
    private boolean sending;
    private boolean loadingState;
    private int transitionalRetries;
    private Runnable pendingCheck;
    private long waitingSeq;
    private Utilities.Callback<Boolean> waitingDone;
    private boolean forcePrompt;

    private volatile long loginSeq;
    private volatile int loginSubId = -1;
    private volatile String loginPhone;
    private int signUpSubId = -1;

    private final SimBindDiagnostics diagnostics;
    private String lastOutcome;
    private int stateTime;
    private String recoveryCorrelation;
    private boolean verifyTapped;
    private Runnable pendingSimDiag;
    private static volatile long backgroundSince;

    private SimBindController(int num) {
        super(num);
        diagnostics = new SimBindDiagnostics(num);
        load();
    }


    private SharedPreferences prefs() {
        return MessagesController.getMainSettings(currentAccount);
    }

    private void load() {
        final SharedPreferences p = prefs();
        frozen = p.getBoolean("simb_frozen", false);
        state = readObject(p.getString("simb_state", null), TLGen_account_SimBindState::TLdeserialize);
        anchorSubId = p.getInt("simb_anchor", -1);
        seq = p.getLong("simb_seq", 0);
        lastReportTime = p.getInt("simb_last_report", 0);
        handledNextCheck = p.getInt("simb_next_check_done", 0);
        lastOutcome = p.getString("simb_outcome", null);
        stateTime = p.getInt("simb_state_time", 0);
        recoveryCorrelation = p.getString("simb_corr", null);
        final String box = p.getString("simb_outbox", null);
        if (box != null) {
            SerializedData data = null;
            try {
                data = new SerializedData(Base64.decode(box, Base64.DEFAULT));
                final int count = data.readInt32(true);
                for (int i = 0; i < count; i++) {
                    outbox.add(TLGen_InputSimStatus.TLdeserialize(data, data.readInt32(true), true));
                }
            } catch (Throwable e) {
                FileLog.e(e);
                outbox.clear();
            } finally {
                if (data != null) {
                    data.cleanup();
                }
            }
        }
        if (frozen) {
            ConnectionsManager.native_setSimBindFrozen(currentAccount, true);
        }
    }

    private void saveState() {
        final SharedPreferences.Editor e = prefs().edit();
        e.putBoolean("simb_frozen", frozen);
        e.putString("simb_state", writeObject(state));
        e.putInt("simb_anchor", anchorSubId);
        e.putInt("simb_last_report", lastReportTime);
        e.putInt("simb_next_check_done", handledNextCheck);
        e.putString("simb_outcome", lastOutcome);
        e.putInt("simb_state_time", stateTime);
        e.putString("simb_corr", recoveryCorrelation);
        if (outbox.isEmpty()) {
            e.remove("simb_outbox");
        } else {
            final SerializedData data = new SerializedData();
            data.writeInt32(outbox.size());
            for (TLGen_InputSimStatus s : outbox) {
                s.serializeToStream(data);
            }
            e.putString("simb_outbox", Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP));
            data.cleanup();
        }
        e.apply();
    }

    private synchronized long nextSeq() {
        long next = seq > 0 ? seq + 1 : System.currentTimeMillis();
        final TLGen_account_SimBindState s = state;
        if (s != null && s.last_seq > 0 && s.last_seq + 1 > next) {
            next = s.last_seq + 1;
        }
        seq = next;
        prefs().edit().putLong("simb_seq", seq).commit();
        return next;
    }

    public void cleanup() {
        Utilities.stageQueue.postRunnable(() -> {
            if (frozen) {
                ConnectionsManager.native_setSimBindFrozen(currentAccount, false);
            }
            frozen = false;
            state = null;
            anchorSubId = signUpSubId = -1;
            synchronized (this) {
                seq = 0;
            }
            outbox.clear();
            lastReportTime = handledNextCheck = floodUntil = retryAt = 0;
            lastReportKey = null;
            launched = sending = loadingState = verifyTapped = forcePrompt = confirmingRequired = false;
            waitingSeq = 0;
            waitingDone = null;
            lastOutcome = recoveryCorrelation = null;
            stateTime = 0;
            if (pendingSimDiag != null) {
                Utilities.stageQueue.cancelRunnable(pendingSimDiag);
                pendingSimDiag = null;
            }
            if (pendingCheck != null) {
                Utilities.stageQueue.cancelRunnable(pendingCheck);
                pendingCheck = null;
            }
            diagnostics.cleanup();
            prefs().edit()
                .remove("simb_frozen").remove("simb_state").remove("simb_anchor").remove("simb_seq").remove("simb_outbox")
                .remove("simb_last_report").remove("simb_next_check_done").remove("simb_prompted").remove("simb_outcome")
                .remove("simb_state_time").remove("simb_corr").apply();
            postChanged();
        });
    }



    public boolean isFrozen() {
        return frozen;
    }

    public boolean isLimited() {
        final TLGen_account_SimBindState s = state;
        return s != null && s.limited && !frozen;
    }

    public TLGen_account_SimBindState getState() {
        return state;
    }

    public boolean isPrimary() {
        final TLGen_account_SimBindState s = state;
        return s != null && s.bound && s.primary;
    }

    public boolean isSecondary() {
        final TLGen_account_SimBindState s = state;
        return s != null && s.bound && !s.primary;
    }

    public boolean isEnabled() {
        return getMessagesController().config.simBindEnabled.get();
    }

    private boolean checksEnabled() {
        final TLGen_account_SimBindState s = state;
        return isEnabled() || s != null && s.required;
    }

    public static boolean canBindOnThisDevice() {
        final SimInfoReader.Snapshot snap = SimInfoReader.read(ApplicationLoader.applicationContext);
        return snap.status == SimInfoReader.STATUS_PRESENT;
    }

    public static String numberPermission() {
        return SimStatusReader.numberPermission();
    }

    public static boolean hasNumberPermission() {
        return SimStatusReader.hasNumberPermission(ApplicationLoader.applicationContext);
    }



    public void onRequiredError() {
        Utilities.stageQueue.postRunnable(() -> {
            if (frozen || confirmingRequired) {
                return;
            }
            confirmingRequired = true;
            log("401 while unfrozen, reading the state");
            loadState(() -> {
                log("frozen by server");
                setFrozen(true);
            });
        });
    }

    public void onLimitedError() {
        Utilities.stageQueue.postRunnable(this::loadState);
    }

    public void processUpdate(TLGen_Update_updateSimBindState update) {
        if (update == null || update.state == null) {
            return;
        }
        Utilities.stageQueue.postRunnable(() -> applyState(update.state, "update"));
    }

    public void onTimerTick() {
        if (!getUserConfig().isClientActivated()) {
            return;
        }
        diagnostics.onTick();
        if (!launched) {
            launched = true;
            onLaunch();
            return;
        }
        final int now = getConnectionsManager().getCurrentTime();
        if (!outbox.isEmpty() && !sending && now >= floodUntil && now >= retryAt) {
            flush();
        }
        final TLGen_account_SimBindState s = state;
        if (isPrimary() && checksEnabled() && s.next_check != 0 && (s.flags & TLObject.FLAG_8) != 0 && now >= s.next_check && handledNextCheck != s.next_check) {
            handledNextCheck = s.next_check;
            saveState();
            check(TRIGGER_DAILY, true);
        }
    }

    private void onLaunch() {
        ensureSimListener();
        log("launch: " + SimInfoReader.read(ApplicationLoader.applicationContext) + " primary=" + isPrimary() + " frozen=" + frozen + " state=" + describe(state));
        if (isPrimary()) {
            check(TRIGGER_LAUNCH, frozen || isLimited());
        } else if (needsState()) {
            loadState();
        }
    }

    private boolean needsState() {
        final TLGen_account_SimBindState s = state;
        return isEnabled() || frozen || s != null && (s.required || s.restricted || s.limited);
    }

    private void onForeground(int backgroundSeconds) {
        Utilities.stageQueue.postRunnable(() -> {
            if (!getUserConfig().isClientActivated()) {
                return;
            }
            if (diagnostics.isEnabled()) {
                final TLGen_InputSimBindDiagnosticEvent e = diagEvent(backgroundSeconds < 0 ? SimBindDiagnostics.TRIGGER_FOREGROUND : SimBindDiagnostics.TRIGGER_RESUME);
                if (backgroundSeconds >= 0) {
                    e.background_seconds = Math.min(31_536_000, backgroundSeconds);
                    e.flags |= TLObject.FLAG_2;
                }
                if (currentAccount == UserConfig.selectedAccount && !frozen) {
                    e.ui_event = "main_shown";
                }
                diagnostics.add(e);
            }
            if (!launched || backgroundSeconds < 0) {
                return;
            }
            if (isPrimary()) {
                check(TRIGGER_RESUME, frozen || isLimited());
            } else if (frozen || isLimited()) {
                loadState();
            } else {
                postPrompt();
            }
        });
    }

    public void onVerificationPush() {
        Utilities.stageQueue.postRunnable(() -> {
            if (!getUserConfig().isClientActivated()) {
                return;
            }
            if (isPrimary()) {
                check(TRIGGER_PUSH, true);
            } else {
                loadState();
            }
        });
    }

    private void onSimEvent() {
        if (!getUserConfig().isClientActivated()) {
            return;
        }
        log("sim event: " + SimInfoReader.read(ApplicationLoader.applicationContext));
        if (diagnostics.isEnabled()) {
            if (pendingSimDiag != null) {
                Utilities.stageQueue.cancelRunnable(pendingSimDiag);
            }
            pendingSimDiag = () -> {
                pendingSimDiag = null;
                diag(SimBindDiagnostics.TRIGGER_SUBSCRIPTION_CHANGED, null, null);
            };
            Utilities.stageQueue.postRunnable(pendingSimDiag, SIM_DEBOUNCE_MS);
        }
        if (isPrimary()) {
            scheduleCheck(TRIGGER_SUBSCRIPTION_CHANGED, false, SIM_DEBOUNCE_MS);
        } else if (!isSecondary()) {
            Utilities.stageQueue.postRunnable(this::postPrompt, SIM_DEBOUNCE_MS);
        }
    }

    public void onPermissionResult(boolean granted) {
        Utilities.stageQueue.postRunnable(() -> {
            log("permission result: " + granted);
            if (isPrimary()) {
                check(TRIGGER_PERMISSION_RESULT, true);
            } else {
                loadState();
            }
        });
    }

    public static final int VERIFY_CLEARED = 0;
    public static final int VERIFY_NEEDS_BIND = 1;
    public static final int VERIFY_FAILED = 2;

    public void verifyNow(Utilities.Callback<Integer> done) {
        Utilities.stageQueue.postRunnable(() -> {
            if (!isPrimary()) {
                AndroidUtilities.runOnUIThread(() -> done.run(VERIFY_NEEDS_BIND));
                return;
            }
            verifyTapped = true;
            verifyReport(done, false);
        });
    }

    private void verifyReport(Utilities.Callback<Integer> done, boolean retried) {
        final long reportSeq = check(TRIGGER_RECOVERY, true);
        if (reportSeq == 0) {
            finishVerify(done, VERIFY_FAILED);
            return;
        }
        waitingSeq = reportSeq;
        waitingDone = ok -> {
            if (!ok) {
                finishVerify(done, VERIFY_FAILED);
                return;
            }
            final TLGen_account_SimBindState s = state;
            if (!frozen && !isLimited() && !asksThisDevice(s)) {
                finishVerify(done, VERIFY_CLEARED);
                return;
            }
            final boolean accepted = s != null && s.last_seq >= reportSeq;
            if (!accepted && !retried) {
                log("verify: report " + reportSeq + " not taken, last_seq " + (s != null ? s.last_seq : 0));
                verifyReport(done, true);
                return;
            }
            finishVerify(done, accepted ? VERIFY_NEEDS_BIND : VERIFY_FAILED);
        };
    }

    private void finishVerify(Utilities.Callback<Integer> done, int result) {
        verifyTapped = false;
        if (result != VERIFY_CLEARED) {
            diag(SimBindDiagnostics.TRIGGER_RECOVERY, "stuck", recoveryCorrelation);
        }
        AndroidUtilities.runOnUIThread(() -> done.run(result));
    }

    private static boolean asksThisDevice(TLGen_account_SimBindState s) {
        return s != null && (s.prompt == TLGen_SimBindPrompt.simBindPromptBind || s.prompt == TLGen_SimBindPrompt.simBindPromptPermission);
    }

    public void onVerifyShown() {
        Utilities.stageQueue.postRunnable(() -> {
            if (recoveryCorrelation != null) {
                return;
            }
            recoveryCorrelation = SimBindDiagnostics.newId();
            diag(SimBindDiagnostics.TRIGGER_RECOVERY, "verify_shown", recoveryCorrelation);
            saveState();
        });
    }

    public boolean isLoginStatusNeeded(String phone) {
        if (TextUtils.isEmpty(phone)) {
            return false;
        }
        for (String prefix : getMessagesController().config.simBindPhonePrefixes.get()) {
            if (!prefix.isEmpty() && phone.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public TLGen_InputSimStatus makeLoginStatus(String phone) {
        final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, phone, -1);
        final TLGen_InputSimStatus status;
        if (r.transitional || r.status == null) {
            status = SimStatusReader.unknown(ApplicationLoader.applicationContext);
        } else {
            status = r.status;
            status.fresh = true;
        }
        status.trigger = TRIGGER_LOGIN;
        status.seq = Math.max(System.currentTimeMillis(), loginSeq + 1);
        status.check_date = (int) (System.currentTimeMillis() / 1000);
        loginSeq = status.seq;
        loginSubId = r.matchedSubscriptionId();
        loginPhone = phone;
        log("login snapshot: " + describe(status));
        return status;
    }

    public void onLogin(boolean signedUp, boolean simCheckRequired) {
        final long snapshotSeq = loginSeq;
        final int snapshotSubId = loginSubId;
        final String snapshotPhone = loginPhone;
        loginSeq = 0;
        loginSubId = -1;
        loginPhone = null;
        Utilities.stageQueue.postRunnable(() -> {
            synchronized (this) {
                if (snapshotSeq > seq) {
                    seq = snapshotSeq;
                    prefs().edit().putLong("simb_seq", seq).commit();
                }
            }
            diagnostics.setPendingLogin(diagEvent(SimBindDiagnostics.TRIGGER_LOGIN));
            if (signedUp && (simCheckRequired || isLoginStatusNeeded(accountPhone()))) {
                signUpSubId = TextUtils.equals(snapshotPhone, accountPhone()) ? snapshotSubId : -1;
                forcePrompt = simCheckRequired;
                loadState();
            }
        });
    }

    public void onAppConfig() {
        Utilities.stageQueue.postRunnable(() -> {
            diagnostics.onConfigChanged();
            if (isEnabled()) {
                ensureSimListener();
                if (launched && state == null && !loadingState) {
                    loadState();
                } else {
                    postPrompt();
                }
            }
        });
    }

    public void beforeLogout(Runnable sendLogOut) {
        final boolean enabled = diagnostics.isEnabled();
        Utilities.stageQueue.postRunnable(() -> diagnostics.beforeLogout(enabled, enabled ? diagEvent(SimBindDiagnostics.TRIGGER_LOGOUT) : null, sendLogOut));
    }



    private void applyState(TLGen_account_SimBindState s, String source) {
        log("state from " + source + ": " + describe(s));
        final TLGen_account_SimBindState old = state;
        state = s;
        stateTime = (int) (System.currentTimeMillis() / 1000);
        if (s.bound && s.primary) {
            ensureSimListener();
        }
        if (old != null && old.primary && !s.primary || !s.bound) {
            anchorSubId = -1;
            outbox.clear();
        }
        if (s.bound && s.primary && anchorSubId <= 0 && signUpSubId > 0) {
            anchorSubId = signUpSubId;
        }
        signUpSubId = -1;
        saveState();
        postChanged();
        if (s.restricted != frozen) {
            setFrozen(s.restricted);
        }
        if (recoveryCorrelation != null && !frozen && !isLimited() && !asksThisDevice(s)) {
            diag(SimBindDiagnostics.TRIGGER_RECOVERY, verifyTapped ? "cleared_tap" : "cleared_auto", recoveryCorrelation);
            recoveryCorrelation = null;
            saveState();
        }
        final boolean warningBefore = old != null && old.prompt == TLGen_SimBindPrompt.simBindPromptWarning;
        if (s.prompt == TLGen_SimBindPrompt.simBindPromptWarning && !warningBefore && isPrimary() && checksEnabled()) {
            scheduleCheck(TRIGGER_RESUME, false, 0);
        }
        postPrompt();
    }

    private void setFrozen(boolean value) {
        if (frozen == value) {
            return;
        }
        frozen = value;
        ConnectionsManager.native_setSimBindFrozen(currentAccount, value);
        saveState();
        postChanged();
        if (!value) {
            log("unfrozen");
            AndroidUtilities.runOnUIThread(() -> {
                getMessagesController().getDifference();
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.simBindUnfrozen);
            });
        }
    }

    public void loadState() {
        loadState(null);
    }

    private void loadState(Runnable onFail) {
        Utilities.stageQueue.postRunnable(() -> {
            final boolean confirming = onFail != null;
            if (loadingState && !confirming) {
                return;
            }
            loadingState = true;
            getConnectionsManager().sendRequest(new TLMethod_account_getSimBindState(), (response, error) -> Utilities.stageQueue.postRunnable(() -> {
                loadingState = false;
                if (confirming) {
                    confirmingRequired = false;
                }
                if (response instanceof TLGen_Updates) {
                    applyResponse((TLGen_Updates) response, "get");
                } else {
                    log("getSimBindState error " + (error != null ? error.text : null));
                    if (confirming) {
                        onFail.run();
                    }
                }
            }), ConnectionsManager.RequestFlagFailOnServerErrors);
        });
    }

    private void applyResponse(TLGen_Updates updates, String source) {
        final ArrayList<TLGen_Update_updateSimBindState> list = MessagesController.findUpdates(updates, TLGen_Update_updateSimBindState.class);
        if (!list.isEmpty()) {
            applyState(list.get(list.size() - 1).state, source);
        }
        getMessagesController().processUpdates(updates, false);
    }

    private void postChanged() {
        AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.simBindStateChanged));
    }



    private void scheduleCheck(String trigger, boolean force, long delayMs) {
        if (pendingCheck != null) {
            Utilities.stageQueue.cancelRunnable(pendingCheck);
        }
        pendingCheck = () -> {
            pendingCheck = null;
            check(trigger, force);
        };
        Utilities.stageQueue.postRunnable(pendingCheck, delayMs);
    }

    private long check(String trigger, boolean force) {
        if (!isPrimary()) {
            return 0;
        }
        final boolean interactive = TRIGGER_RECOVERY.equals(trigger) || TRIGGER_PERMISSION_RESULT.equals(trigger);
        if (!interactive && !checksEnabled()) {
            return 0;
        }
        final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, accountPhone(), anchorSubId);
        if (r.transitional) {
            log("check (" + trigger + "): transitional SIM state");
            if (transitionalRetries++ < TRANSITIONAL_RETRIES) {
                scheduleCheck(trigger, force, SIM_DEBOUNCE_MS * 2);
            }
            return 0;
        }
        transitionalRetries = 0;
        final String key = reportKey(r.status);
        final int now = getConnectionsManager().getCurrentTime();
        if (!force && key.equals(lastReportKey) && now - lastReportTime < REPORT_MIN_INTERVAL) {
            return 0;
        }
        final TLGen_InputSimStatus status = r.status;
        status.trigger = trigger;
        status.seq = nextSeq();
        status.check_date = (int) (System.currentTimeMillis() / 1000);
        status.fresh = true;
        lastReportKey = key;
        log("check (" + trigger + "): " + describe(status));
        enqueue(status, key);
        saveState();
        if (interactive) {
            retryAt = 0;
        }
        flush();
        return status.seq;
    }

    private static String reportKey(TLGen_InputSimStatus s) {
        final StringBuilder sb = new StringBuilder().append(s.status).append(':').append(s.matched_subscription_id).append(':').append(s.ambiguous).append(':').append(s.active_subscription_count);
        if (s.slots != null) {
            for (TLGen_InputSimSlot slot : s.slots) {
                sb.append('/').append(slot.slot_index).append(',').append(slot.subscription_id).append(',').append(slot.number_readable).append(',').append(slot.number_matches);
            }
        }
        return sb.toString();
    }

    private void enqueue(TLGen_InputSimStatus status, String key) {
        for (int i = outbox.size() - 1; i >= 0; i--) {
            if (key.equals(reportKey(outbox.get(i)))) {
                outbox.remove(i);
            }
        }
        outbox.add(status);
        while (outbox.size() > OUTBOX_MAX) {
            outbox.remove(0);
        }
    }

    private void flush() {
        if (sending || outbox.isEmpty()) {
            return;
        }
        final int now = getConnectionsManager().getCurrentTime();
        if (now < floodUntil || now < retryAt) {
            return;
        }
        sending = true;
        final TLGen_InputSimStatus status = outbox.get(0);
        final TLMethod_account_reportSimStatus req = new TLMethod_account_reportSimStatus();
        req.status = status;
        getConnectionsManager().sendRequest(req, (response, error) -> Utilities.stageQueue.postRunnable(() -> {
            sending = false;
            final int time = getConnectionsManager().getCurrentTime();
            boolean drop = false, ok = false;
            if (response instanceof TLGen_Updates) {
                drop = ok = true;
                retryAt = 0;
                lastReportTime = time;
                lastOutcome = "ok";
                applyResponse((TLGen_Updates) response, "report");
                if (state != null && state.restricted) {
                    lastOutcome = "restricted";
                }
            } else if (error != null) {
                log("report error " + error.text);
                final String outcome = SimBindDiagnostics.outcomeOf(error);
                if (outcome != null) {
                    lastOutcome = outcome;
                }
                if (error.text != null && error.text.startsWith("FLOOD_WAIT_")) {
                    floodUntil = time + Math.max(RETRY_INTERVAL, Utilities.parseInt(error.text));
                } else if (error.code == 400 || error.code == 403 || "SIM_BIND_NOT_IN_SCOPE".equals(error.text) || "SIM_BIND_MOBILE_REQUIRED".equals(error.text)) {
                    drop = true;
                } else {
                    retryAt = time + RETRY_INTERVAL;
                }
            }
            if (drop) {
                outbox.remove(status);
            }
            saveState();
            if (waitingDone != null && waitingSeq == status.seq) {
                final Utilities.Callback<Boolean> done = waitingDone;
                waitingDone = null;
                waitingSeq = 0;
                done.run(ok);
            }
            if (drop) {
                flush();
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }



    private TLGen_InputSimStatus bindStatus(int smsSubId) {
        final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, accountPhone(), smsSubId > 0 ? smsSubId : anchorSubId);
        if (r.transitional || r.status == null) {
            return null;
        }
        final TLGen_InputSimStatus status = r.status;
        status.trigger = frozen ? TRIGGER_RECOVERY : TRIGGER_BIND;
        status.seq = nextSeq();
        status.check_date = (int) (System.currentTimeMillis() / 1000);
        status.fresh = true;
        return status;
    }

    public void prepareFlowA(String phoneCodeHash, String code, int smsSubId, Utilities.Callback2<TLGen_InputSimInfo, TLGen_InputSimStatus> done) {
        Utilities.stageQueue.postRunnable(() -> {
            final String key = phoneCodeHash + "|" + code;
            if (!key.equals(flowAKey)) {
                flowAKey = key;
                flowAStatus = bindStatus(smsSubId);
                flowAInfo = makeBindSimInfo(smsSubId);
            }
            final TLGen_InputSimInfo info = flowAInfo;
            final TLGen_InputSimStatus status = flowAStatus;
            AndroidUtilities.runOnUIThread(() -> done.run(info, status));
        });
    }

    private String flowAKey;
    private TLGen_InputSimInfo flowAInfo;
    private TLGen_InputSimStatus flowAStatus;

    public boolean canTryNative() {
        if (!getMessagesController().config.simBindNative.get() || !hasNumberPermission()) {
            return false;
        }
        final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, accountPhone(), anchorSubId);
        return !r.transitional && r.isMatched() && !r.status.ambiguous && r.matchedSubscriptionId() > 0;
    }

    public void bindNative(Utilities.Callback<String> done) {
        final Utilities.Callback<String> result = r -> AndroidUtilities.runOnUIThread(() -> done.run(r));
        getConnectionsManager().sendRequest(new TLMethod_account_requestSimBindNative(), (response, error) -> Utilities.stageQueue.postRunnable(() -> {
            if (!(response instanceof TLGen_account_SimBindNonce)) {
                log("requestSimBindNative error " + (error != null ? error.text : null));
                result.run(error == null || "SIM_BIND_UNAVAILABLE".equals(error.text) ? BIND_FALLBACK : error.text);
                return;
            }
            final String nonce = ((TLGen_account_SimBindNonce) response).nonce;
            final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, accountPhone(), anchorSubId);
            if (r.transitional || !r.isMatched() || r.status.ambiguous || r.matchedSubscriptionId() <= 0) {
                log("native: no match on the live check");
                result.run(BIND_FALLBACK);
                return;
            }
            final TLGen_InputSimStatus status = r.status;
            status.trigger = frozen ? TRIGGER_RECOVERY : TRIGGER_BIND;
            status.seq = nextSeq();
            status.check_date = (int) (System.currentTimeMillis() / 1000);
            status.fresh = true;
            confirmNative(nonce, status, true, result);
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    private void confirmNative(String nonce, TLGen_InputSimStatus status, boolean mayRetry, Utilities.Callback<String> result) {
        final TLMethod_account_confirmSimBindNative req = new TLMethod_account_confirmSimBindNative();
        req.nonce = nonce;
        req.status = status;
        getConnectionsManager().sendRequest(req, (response, error) -> Utilities.stageQueue.postRunnable(() -> {
            if (response instanceof TLGen_Updates) {
                onBound((TLGen_Updates) response, status.matched_subscription_id, "none");
                result.run(BIND_OK);
                return;
            }
            final String text = error != null ? error.text : null;
            log("confirmSimBindNative error " + text);
            onBindFailed(error, "none");
            if ("SIM_BIND_STORE_FAILED".equals(text) && mayRetry) {
                loadState();
                Utilities.stageQueue.postRunnable(() -> confirmNative(nonce, status, false, result), 2_000);
            } else if (ERROR_STRONG_PRIMARY.equals(text)) {
                result.run(BIND_STRONG_PRIMARY);
            } else if ("SIM_BIND_NATIVE_REJECTED".equals(text) || "SIM_BIND_UNAVAILABLE".equals(text)) {
                result.run(BIND_FALLBACK);
            } else {
                result.run(text != null ? text : "error");
            }
        }), ConnectionsManager.RequestFlagFailOnServerErrors);
    }

    public void onBound(TLGen_Updates updates, int subId, String codeEntry) {
        Utilities.stageQueue.postRunnable(() -> {
            final String correlation = recoveryCorrelation;
            anchorSubId = subId > 0 ? subId : -1;
            outbox.clear();
            lastReportTime = getConnectionsManager().getCurrentTime();
            lastOutcome = "ok";
            flowAKey = null;
            verifyTapped = true;
            applyResponse(updates, "bind");
            verifyTapped = false;
            saveState();
            diagBind(codeEntry, correlation);
        });
    }

    public void onBindFailed(TLRPC.TL_error error, String codeEntry) {
        Utilities.stageQueue.postRunnable(() -> {
            final String outcome = SimBindDiagnostics.outcomeOf(error);
            if (outcome != null) {
                lastOutcome = outcome;
                saveState();
            }
            if (error != null && "SIM_BIND_STATUS_INVALID".equals(error.text)) {
                flowAKey = null;
            }
            diagBind(codeEntry, recoveryCorrelation);
        });
    }

    private static TLGen_InputSimInfo makeBindSimInfo(int smsSubId) {
        final SimInfoReader.Snapshot snap = SimInfoReader.read(ApplicationLoader.applicationContext);
        final TLGen_InputSimInfo info = new TLGen_InputSimInfo();
        int subId = -1;
        if (smsSubId > 0 && (snap.subIds.length == 0 || snap.hasSubId(smsSubId))) {
            subId = smsSubId;
        } else if (snap.subIds.length == 1) {
            subId = snap.subIds[0];
        }
        if (subId > 0) {
            info.subscription_id = subId;
            info.flags |= TLObject.FLAG_0;
            info.carrier = snap.carrierOf(subId);
            if (info.carrier == null) {
                info.carrier = snap.carrier;
            }
        } else {
            info.ambiguous = snap.subIds.length > 1;
            info.carrier = snap.carrier;
        }
        if ((info.flags & TLObject.FLAG_0) == 0 && !info.ambiguous && TextUtils.isEmpty(info.carrier)) {
            return null;
        }
        return info;
    }

    private String accountPhone() {
        final TLGen_User user = getUserConfig().getCurrentUser();
        return user != null ? user.phone : null;
    }



    public int promptToShow() {
        final TLGen_account_SimBindState s = state;
        if (s == null || s.prompt == null || frozen || !isEnabled()) {
            return -1;
        }
        final int kind;
        if (s.prompt == TLGen_SimBindPrompt.simBindPromptPermission) {
            if (hasNumberPermission()) {
                return -1;
            }
            kind = PROMPT_PERMISSION;
        } else if (s.prompt == TLGen_SimBindPrompt.simBindPromptBind) {
            if (isSecondary()) {
                return -1;
            }
            kind = PROMPT_BIND;
        } else {
            return -1;
        }
        if (!canBindOnThisDevice()) {
            return -1;
        }
        final int interval = getMessagesController().config.simBindPromptInterval.get();
        if (!(forcePrompt && kind == PROMPT_BIND) && getConnectionsManager().getCurrentTime() - prefs().getInt("simb_prompted", 0) < interval) {
            return -1;
        }
        return kind;
    }

    public void markPrompted() {
        forcePrompt = false;
        prefs().edit().putInt("simb_prompted", getConnectionsManager().getCurrentTime()).apply();
    }

    private void postPrompt() {
        if (isLimited() || promptToShow() >= 0) {
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.simBindSuggest));
        }
    }



    private static boolean simListenerRegistered;

    private static void ensureSimListener() {
        AndroidUtilities.runOnUIThread(() -> {
            if (simListenerRegistered) {
                return;
            }
            simListenerRegistered = true;
            final Context context = ApplicationLoader.applicationContext;
            if (!SimInfoReader.hasTelephony(context)) {
                return;
            }
            try {
                ContextCompat.registerReceiver(context, new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        dispatchSimEvent();
                    }
                }, new IntentFilter("android.intent.action.SIM_STATE_CHANGED"), ContextCompat.RECEIVER_NOT_EXPORTED);
            } catch (Throwable e) {
                FileLog.e(e);
            }
            try {
                final SubscriptionManager sm = (SubscriptionManager) context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
                if (sm != null) {
                    final SubscriptionManager.OnSubscriptionsChangedListener listener = new SubscriptionManager.OnSubscriptionsChangedListener() {
                        private boolean first = true;

                        @Override
                        public void onSubscriptionsChanged() {
                            if (first) {
                                first = false;
                                return;
                            }
                            dispatchSimEvent();
                        }
                    };
                    if (Build.VERSION.SDK_INT >= 30) {
                        sm.addOnSubscriptionsChangedListener(context.getMainExecutor(), listener);
                    } else {
                        sm.addOnSubscriptionsChangedListener(listener);
                    }
                }
            } catch (Throwable e) {
                FileLog.e(e);
            }
        });
    }

    private static void dispatchSimEvent() {
        Utilities.stageQueue.postRunnable(() -> {
            for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
                final SimBindController c = Instance[a];
                if (c != null) {
                    c.onSimEvent();
                }
            }
        });
    }

    public static void onAppForeground() {
        final long since = backgroundSince;
        final int backgroundSeconds = since == 0 ? -1 : (int) Math.max(0, (SystemClock.elapsedRealtime() - since) / 1000);
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                getInstance(a).onForeground(backgroundSeconds);
            }
        }
    }

    public static void onAppBackground() {
        backgroundSince = SystemClock.elapsedRealtime();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (UserConfig.getInstance(a).isClientActivated()) {
                final SimBindController c = getInstance(a);
                Utilities.stageQueue.postRunnable(() -> c.diag(SimBindDiagnostics.TRIGGER_BACKGROUND, null, null));
            }
        }
    }



    public static final int DEBUG_REPORT_MATCHED = 0;
    public static final int DEBUG_REPORT_MISSING = 1;
    public static final int DEBUG_REPORT_MISMATCH = 2;

    public void debugSendReport(int kind, Utilities.Callback<Boolean> done) {
        Utilities.stageQueue.postRunnable(() -> {
            if (!isPrimary()) {
                AndroidUtilities.runOnUIThread(() -> done.run(false));
                return;
            }
            final SimStatusReader.Result r = SimStatusReader.read(ApplicationLoader.applicationContext, accountPhone(), anchorSubId);
            final TLGen_InputSimStatus status = r.status != null ? r.status : new TLGen_InputSimStatus();
            if (kind == DEBUG_REPORT_MISSING) {
                status.status = TLGen_SimMatchStatus.simMatchStatusSimMissing;
                status.slots = null;
                status.flags &= ~TLObject.FLAG_1;
                status.ambiguous = false;
                status.active_subscription_count = 0;
                status.flags |= TLObject.FLAG_4;
            } else if (kind == DEBUG_REPORT_MISMATCH) {
                status.status = TLGen_SimMatchStatus.simMatchStatusNumberMismatch;
                if (status.slots != null) {
                    for (TLGen_InputSimSlot slot : status.slots) {
                        slot.number_readable = (slot.flags & TLObject.FLAG_0) != 0;
                        slot.number_matches = false;
                    }
                }
            } else {
                status.status = TLGen_SimMatchStatus.simMatchStatusMatched;
                if (status.slots != null && !status.slots.isEmpty()) {
                    TLGen_InputSimSlot target = status.slots.get(0);
                    for (TLGen_InputSimSlot slot : status.slots) {
                        if (slot.subscription_id == anchorSubId) {
                            target = slot;
                        }
                    }
                    target.number_readable = target.number_matches = (target.flags & TLObject.FLAG_0) != 0;
                    if (target.number_matches) {
                        status.matched_subscription_id = target.subscription_id;
                        status.flags |= TLObject.FLAG_1;
                        status.ambiguous = false;
                    }
                }
            }
            if (status.status == null) {
                AndroidUtilities.runOnUIThread(() -> done.run(false));
                return;
            }
            status.env = SimStatusReader.readEnvironment(ApplicationLoader.applicationContext);
            status.trigger = TRIGGER_RECOVERY;
            status.seq = nextSeq();
            status.check_date = (int) (System.currentTimeMillis() / 1000);
            status.fresh = true;
            log("debug report: " + describe(status));
            enqueue(status, reportKey(status));
            saveState();
            waitingSeq = status.seq;
            waitingDone = ok -> AndroidUtilities.runOnUIThread(() -> done.run(ok));
            retryAt = 0;
            flush();
        });
    }



    private void diag(String trigger, String uiEvent, String correlation) {
        if (!diagnostics.isEnabled()) {
            return;
        }
        final TLGen_InputSimBindDiagnosticEvent e = diagEvent(trigger);
        e.ui_event = uiEvent;
        e.correlation_id = correlation;
        diagnostics.add(e);
    }

    private void diagBind(String codeEntry, String correlation) {
        if (!diagnostics.isEnabled()) {
            return;
        }
        final TLGen_InputSimBindDiagnosticEvent e = diagEvent(SimBindDiagnostics.TRIGGER_BIND);
        e.correlation_id = correlation;
        e.code_entry = codeEntry;
        if (!"none".equals(codeEntry)) {
            if (!SmsReceiver.retrieverStarted) {
                e.retriever_result = "not_started";
            } else {
                e.retriever_result = SmsReceiver.retrieverResult;
                e.retriever_error = SmsReceiver.retrieverError;
            }
        }
        diagnostics.add(e);
    }

    private TLGen_InputSimBindDiagnosticEvent diagEvent(String trigger) {
        final Context context = ApplicationLoader.applicationContext;
        final TLGen_InputSimBindDiagnosticEvent e = new TLGen_InputSimBindDiagnosticEvent();
        e.event_id = SimBindDiagnostics.newId();
        e.trigger = trigger;
        e.network = networkKind(context);
        e.client_date = (int) (System.currentTimeMillis() / 1000);
        final long start = SystemClock.elapsedRealtime();
        final SimInfoReader.Snapshot snap = SimInfoReader.read(context);
        final int[] ready = new int[1];
        e.subscriptions = SimInfoReader.readSubscriptions(context, ready);
        e.check_duration_ms = (int) Math.min(3_600_000, SystemClock.elapsedRealtime() - start);
        e.active_subscription_count = ready[0];
        e.flags |= TLObject.FLAG_1 | TLObject.FLAG_3;
        final TLGen_account_SimBindState s = state;
        if (s != null && s.bound && s.primary) {
            e.reason = reasonOf(snap, context);
            e.sim_changed = anchorSubId > 0 && snap.subIds.length > 0 && !snap.hasSubId(anchorSubId);
        }
        e.sim_present = snap.status == SimInfoReader.STATUS_PRESENT;
        if (snap.status == SimInfoReader.STATUS_PRESENT) {
            e.sim = diagSimInfo(snap);
        }
        if (anchorSubId > 0) {
            e.local_bound_subscription_id = anchorSubId;
            e.flags |= TLObject.FLAG_6;
        }
        if (s != null && stateTime > 0) {
            e.cached_state_age_seconds = Math.max(0, Math.min(31_536_000, e.client_date - stateTime));
            e.flags |= TLObject.FLAG_9;
        }
        e.last_server_outcome = lastOutcome;
        return e;
    }

    private String reasonOf(SimInfoReader.Snapshot snap, Context context) {
        switch (snap.status) {
            case SimInfoReader.STATUS_PRESENT:
                if (snap.subIds.length == 0) {
                    return Build.VERSION.SDK_INT < 29 && !SimInfoReader.hasPhoneStatePermission(context) ? "permission_missing" : "other";
                }
                if (anchorSubId <= 0) {
                    return "bound_missing";
                }
                return snap.hasSubId(anchorSubId) ? "bound_ready" : "different_subscription";
            case SimInfoReader.STATUS_ABSENT:
                return "no_subscription";
            default:
                return "other";
        }
    }

    private TLGen_InputSimInfo diagSimInfo(SimInfoReader.Snapshot snap) {
        final TLGen_InputSimInfo info = new TLGen_InputSimInfo();
        int subId = anchorSubId > 0 && snap.hasSubId(anchorSubId) ? anchorSubId : -1;
        if (subId < 0 && snap.subIds.length == 1) {
            subId = snap.subIds[0];
        }
        if (subId > 0) {
            info.subscription_id = subId;
            info.flags |= TLObject.FLAG_0;
        } else if (snap.subIds.length > 1) {
            info.ambiguous = true;
        }
        info.carrier = subId > 0 ? snap.carrierOf(subId) : snap.carrier;
        if ((info.flags & TLObject.FLAG_0) == 0 && !info.ambiguous && TextUtils.isEmpty(info.carrier)) {
            return null;
        }
        return info;
    }

    private static String networkKind(Context context) {
        try {
            final ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
            final Network network = cm != null ? cm.getActiveNetwork() : null;
            final NetworkCapabilities caps = network != null ? cm.getNetworkCapabilities(network) : null;
            if (caps == null) {
                return "offline";
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
                return "wifi";
            }
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
                return "cellular";
            }
            return "other";
        } catch (Throwable e) {
            return "other";
        }
    }


    private interface Reader<T> {
        T read(SerializedData data, int constructor, boolean exception);
    }

    private static <T> T readObject(String base64, Reader<T> reader) {
        if (base64 == null) {
            return null;
        }
        SerializedData data = null;
        try {
            data = new SerializedData(Base64.decode(base64, Base64.DEFAULT));
            return reader.read(data, data.readInt32(true), true);
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        } finally {
            if (data != null) {
                data.cleanup();
            }
        }
    }

    private static String writeObject(TLObject object) {
        if (object == null) {
            return null;
        }
        final SerializedData data = new SerializedData(object.getObjectSize());
        object.serializeToStream(data);
        final String result = Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP);
        data.cleanup();
        return result;
    }

    private static String describe(TLGen_account_SimBindState s) {
        if (s == null) {
            return "null";
        }
        return "bound=" + s.bound + " primary=" + s.primary + " weak=" + s.weak + " required=" + s.required + " restricted=" + s.restricted
            + " limited=" + s.limited + " until=" + s.until_date + " prompt=" + s.prompt
            + " next_check=" + s.next_check + " last_seq=" + s.last_seq;
    }

    private static String describe(TLGen_InputSimStatus s) {
        final StringBuilder sb = new StringBuilder().append(s.status)
            .append(" seq=").append(s.seq).append(" matched=").append(s.matched_subscription_id).append(" ambiguous=").append(s.ambiguous)
            .append(" count=").append(s.active_subscription_count);
        if (s.slots != null) {
            for (TLGen_InputSimSlot slot : s.slots) {
                sb.append(" [slot ").append(slot.slot_index).append(" sub=").append(slot.subscription_id).append(" readable=").append(slot.number_readable)
                    .append(" matches=").append(slot.number_matches).append(" mcc=").append(slot.home_mcc_mnc).append(']');
            }
        }
        if (s.env != null) {
            sb.append(" env wifi=").append(s.env.wifi).append(" cell=").append(s.env.cellular).append(" vpn=").append(s.env.vpn).append(" airplane=").append(s.env.airplane);
        }
        return sb.toString();
    }

    private void log(String s) {
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("simbind" + currentAccount + ": " + s);
        }
    }
}
