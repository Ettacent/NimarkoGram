// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.function.Consumer;
import java.util.LinkedHashSet;
import java.util.Set;

public final class NativeFeedSources {
    private NativeFeedSources() {}
    private static final Set<Long> NONE = Collections.emptySet();
    private static final State[] accounts = new State[UserConfig.MAX_ACCOUNT_COUNT];
    private static final ServerAccess[] serverAccess = new ServerAccess[UserConfig.MAX_ACCOUNT_COUNT];
    public record Snapshot(String id, String name, Set<Long> dialogs, long generation) {
        boolean sameDataScope(Snapshot other) {
            return other != null && id.equals(other.id) && generation == other.generation
                    && dialogs.equals(other.dialogs);
        }
    }
    public record AccessStamp(long user, int login, long session, long dialog, long revision) {}

    private static final class ServerAccess {
        final long user, session;
        final int login;
        final java.util.HashSet<Long> denied = new java.util.HashSet<>();
        final java.util.HashMap<Long, Long> revisions = new java.util.HashMap<>();
        ServerAccess(long user, int login, long session) {
            this.user = user;
            this.login = login;
            this.session = session;
        }
    }

    private static ServerAccess access(int account) {
        UserConfig config = UserConfig.getInstance(account);
        long session = InAppNotifications.session(account);
        ServerAccess entry = serverAccess[account];
        if (entry == null || entry.user != config.getClientUserId() || entry.login != config.loginTime || entry.session != session) {
            serverAccess[account] = entry = new ServerAccess(config.getClientUserId(), config.loginTime, session);
        }
        return entry;
    }

    public static synchronized boolean isServerDenied(int account, long dialog) {
        return account >= 0 && account < serverAccess.length && access(account).denied.contains(dialog);
    }

    public static synchronized AccessStamp accessStamp(int account, long dialog) {
        ServerAccess state = access(account);
        return new AccessStamp(state.user, state.login, state.session, dialog, state.revisions.getOrDefault(dialog, 0L));
    }

    public static synchronized boolean denyServerAccess(int account, long dialog) {
        ServerAccess state = access(account);
        if (dialog >= 0 || state.user == 0 || !state.denied.add(dialog)) return false;
        state.revisions.merge(dialog, 1L, Long::sum);
        return true;
    }

    public static synchronized boolean restoreServerAccess(int account, long dialog, AccessStamp stamp) {
        ServerAccess state = access(account);
        if (!accessStamp(account, dialog).equals(stamp) || !state.denied.remove(dialog)) return false;
        state.revisions.merge(dialog, 1L, Long::sum);
        return true;
    }

    private static final class State {
        String encoded, id = "", name = "";
        long user, session, generation;
        int login;
        FeedGroups.Group group;
        Set<Long> dialogs = NONE;
        boolean catalogTried;
        ArrayList<Consumer<Boolean>> catalogWaiters;
        long epoch;
    }

    private static synchronized State state(int account) {
        if (account < 0 || account >= accounts.length) return new State();
        State state = accounts[account];
        if (state == null) accounts[account] = state = new State();
        UserConfig config = UserConfig.getInstance(account);
        long user = UserConfig.selectedAccount == account && config.isClientActivated() ? config.getClientUserId() : 0;
        long session = InAppNotifications.session(account);
        int login = config.loginTime;
        String encoded;
        try { encoded = user == 0 ? "" : config.getPreferences().getString(FeedStore.PREFERENCE_KEY, ""); }
        catch (ClassCastException invalidSavedCategory) { encoded = ""; }
        boolean sameOwner = state.user == user && state.session == session && state.login == login;
        if (!sameOwner || !java.util.Objects.equals(state.encoded, encoded)) {
            FeedGroups.Group previous = state.group;
            FeedGroups.Group next = null;
            if (user != 0) {
                FeedGroups groups = FeedStore.load(config);
                next = groups.find(groups.selected);
            }
            boolean renamed = sameOwner && previous != null && next != null
                    && previous.id.equals(next.id) && previous.peers.equals(next.peers)
                    && !previous.name.equals(next.name);
            state.user = user;
            state.session = session;
            state.login = login;
            state.encoded = encoded;
            state.group = next;
            state.id = next == null ? "" : next.id;
            state.name = next == null ? "" : next.name;
            if (!renamed) {
                state.dialogs = NONE;
                state.catalogTried = false;
                state.catalogWaiters = null;
                state.epoch++;
                state.generation++;
            }
        }
        if (state.group != null) {
            MessagesController controller = MessagesController.getInstance(account);
            LinkedHashSet<Long> allowed = new LinkedHashSet<>();
            for (long peer : state.group.peers) {
                TLRPC.Chat chat = controller.getChat(peer);
                TLRPC.Dialog dialog = controller.getDialog(-peer);
                if (dialog == null && AppConfig.askBiometricsToOpenArchive) continue;
                if (FeedData.eligible(controller, account, chat, dialog != null && dialog.folder_id == 1)) allowed.add(-peer);
            }
            if (!allowed.equals(state.dialogs)) {
                state.dialogs = Collections.unmodifiableSet(allowed);
                state.generation++;
            }
        }
        return state;
    }

    public static synchronized Snapshot snapshot(int account) {
        State s = state(account);
        return new Snapshot(s.id, s.name, s.dialogs, s.generation);
    }
    public static synchronized String selectedId(int account) { return state(account).id; }
    public static synchronized String selectedName(int account) { return state(account).name; }
    public static synchronized Set<Long> dialogs(int account) { return state(account).dialogs; }
    public static synchronized long generation(int account) { return state(account).generation; }

    public static void warmSelected(int account) {
        awaitSelectedCatalog(account, null);
    }

    public static boolean awaitSelectedCatalog(int account, Consumer<Boolean> onReady) {
        State s = state(account);
        if (s.catalogWaiters != null) {
            if (onReady != null) s.catalogWaiters.add(onReady);
            return true;
        }
        if (s.group == null || s.catalogTried) return false;
        MessagesController mc = MessagesController.getInstance(account);
        Set<Long> missing = new LinkedHashSet<>();
        for (long peer : s.group.peers) {
            TLRPC.Chat chat = mc.getChat(peer);
            if (chat == null || chat.min) missing.add(peer);
        }
        if (missing.isEmpty()) return false;
        long epoch = s.epoch;
        s.catalogTried = true;
        s.catalogWaiters = new ArrayList<>();
        if (onReady != null) s.catalogWaiters.add(onReady);
        if (!FeedData.loadCatalog(MessagesStorage.getInstance(account), missing, (found, failed) -> {
            State current = state(account);
            if (current != s || current.epoch != epoch) return;
            ArrayList<Consumer<Boolean>> waiters = current.catalogWaiters;
            current.catalogWaiters = null;
            current.catalogTried = !failed;
            if (!failed) {
                long previous = current.generation;
                for (long peer : missing) {
                    FeedData.Subscription row = found.get(peer);
                    TLRPC.Chat live = mc.getChat(peer);
                    if (row == null || row.chat.id != peer || live != null && !live.min
                            || !FeedData.eligible(mc, account, row.chat, row.archived)) continue;
                    mc.putChat(row.chat, true);
                }
                if (generation(account) != previous) TimelineController.sourcesChanged(account);
            }
            for (Consumer<Boolean> waiter : waiters) waiter.accept(failed);
        })) {
            s.catalogWaiters = null;
            s.catalogTried = false;
            return false;
        }
        return true;
    }
}
