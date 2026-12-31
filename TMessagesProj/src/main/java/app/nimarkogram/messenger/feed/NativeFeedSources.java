// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import app.nimarkogram.messenger.utils.chats.ChatsPasswordHelper;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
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
    public record AccessStamp(long user, int login, long session, long dialog, long revision, long membership) {
        public boolean matchesMembership(int account) {
            synchronized (NativeFeedSources.class) {
                ServerAccess state = access(account);
                return user == state.user && login == state.login && session == state.session
                        && membership == state.membershipChanges.getOrDefault(dialog, 0L);
            }
        }
    }

    private static final class ServerAccess {
        final long user, session;
        final int login;
        final java.util.HashSet<Long> denied = new java.util.HashSet<>();
        final java.util.HashSet<Long> leftOnly = new java.util.HashSet<>();
        final java.util.HashMap<Long, Long> revisions = new java.util.HashMap<>();
        final java.util.HashMap<Long, Long> lastGrantRevision = new java.util.HashMap<>();
        final java.util.HashMap<Long, Long> membershipChanges = new java.util.HashMap<>();
        long operation;
        final String preferenceKey;
        ServerAccess(UserConfig config, long session) {
            user = config.getClientUserId();
            login = config.loginTime;
            preferenceKey = "nm_feed_denied_channels_" + user + "_" + login;
            if (user != 0) {
                for (String id : config.getPreferences().getStringSet(preferenceKey, Collections.emptySet())) {
                    try {
                        long dialog = Long.parseLong(id);
                        if (dialog < 0) denied.add(dialog);
                    } catch (NumberFormatException ignored) {}
                }
            }
            if (!denied.isEmpty()) {
                Set<String> left = config.getPreferences().getStringSet(preferenceKey + "_left", Collections.emptySet());
                for (long dialog : denied) if (left.contains(Long.toString(dialog))) leftOnly.add(dialog);
            }
            this.session = session;
        }
    }

    private static void saveDenied(int account, ServerAccess access) {
        android.content.SharedPreferences.Editor editor = UserConfig.getInstance(account).getPreferences().edit();
        if (access.denied.isEmpty()) {
            editor.remove(access.preferenceKey);
        } else {
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (long dialog : access.denied) ids.add(Long.toString(dialog));
            editor.putStringSet(access.preferenceKey, ids);
        }
        String key = access.preferenceKey + "_left";
        if (access.leftOnly.isEmpty()) editor.remove(key);
        else {
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (long dialog : access.leftOnly) ids.add(Long.toString(dialog));
            editor.putStringSet(key, ids);
        }
        editor.apply();
        AndroidUtilities.runOnUIThread(() -> {
            if (!InAppNotifications.isCurrent(account, access.user, access.session)
                    || UserConfig.getInstance(account).loginTime != access.login) return;
            InAppNotifications.onChannelAccessChanged();
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.feedChannelAccessChanged);
        });
    }

    static boolean configured(int account, long dialog) {
        for (FeedGroups.Group group : FeedStore.load(UserConfig.getInstance(account)).groups) {
            if (group.peers.contains(-dialog)) return true;
        }
        return false;
    }

    private static ServerAccess access(int account) {
        UserConfig config = UserConfig.getInstance(account);
        long session = InAppNotifications.session(account);
        ServerAccess entry = serverAccess[account];
        if (entry == null || entry.user != config.getClientUserId() || entry.login != config.loginTime || entry.session != session) {
            serverAccess[account] = entry = new ServerAccess(config, session);
        }
        return entry;
    }

    public static synchronized boolean isServerDenied(int account, long dialog) {
        return account >= 0 && account < serverAccess.length && access(account).denied.contains(dialog);
    }

    public static synchronized AccessStamp accessStamp(int account, long dialog) {
        ServerAccess state = access(account);
        return new AccessStamp(state.user, state.login, state.session, dialog, state.revisions.getOrDefault(dialog, 0L),
                state.membershipChanges.getOrDefault(dialog, 0L));
    }

    public static boolean allowsNews(int account, long dialog, boolean added) {
        if (dialog >= 0 || dialog == Long.MIN_VALUE || ChatsPasswordHelper.isChatLocked(account, dialog)) return false;
        MessagesController controller = MessagesController.getInstance(account);
        TLGen_Chat chat = controller.getChat(-dialog);
        if (chat == null || chat.id != -dialog || !chat.broadcast || !ChatObject.isChannelAndNotMegaGroup(chat)
                || ChatObject.isKickedFromChat(chat) || chat.monoforum
                || controller.getRestrictionReason(chat.restriction_reason) != null) return false;
        boolean publicRecommendation = !added && ChatObject.isPublic(chat);
        if ((chat.left || chat.min) && !publicRecommendation) return false;
        if (AppConfig.askBiometricsToOpenArchive) {
            TLGen_Dialog row = controller.getDialog(dialog);
            if (row == null ? !publicRecommendation || !chat.left : row.folder_id == 1) return false;
        }
        synchronized (NativeFeedSources.class) {
            ServerAccess state = access(account);
            return state.user != 0 && (!state.denied.contains(dialog)
                    || publicRecommendation && state.leftOnly.contains(dialog));
        }
    }

    static synchronized boolean acceptsReadDenial(int account, long dialog, AccessStamp stamp) {
        ServerAccess state = access(account);
        return stamp != null && dialog == stamp.dialog && stamp.user == state.user && stamp.login == state.login
                && stamp.session == state.session && state.user != 0
                && stamp.revision >= state.lastGrantRevision.getOrDefault(dialog, 0L)
                && (!state.denied.contains(dialog) || state.leftOnly.contains(dialog));
    }

    private static void recordGrant(ServerAccess state, long dialog) {
        state.lastGrantRevision.put(dialog, state.revisions.merge(dialog, 1L, Long::sum));
    }

    public static boolean denyServerAccess(int account, long dialog) {
        return denyServerAccess(account, dialog, false);
    }

    static synchronized boolean denyServerAccess(int account, long dialog, boolean membershipOnly) {
        ServerAccess state = access(account);
        if (dialog >= 0 || state.user == 0) return false;
        if (membershipOnly && state.denied.contains(dialog)) return false;
        state.revisions.merge(dialog, 1L, Long::sum);
        if (state.denied.add(dialog)) {
            if (membershipOnly) state.leftOnly.add(dialog);
        } else if (!state.leftOnly.remove(dialog)) {
            return false;
        }
        saveDenied(account, state);
        return true;
    }

    public static synchronized boolean restoreServerAccess(int account, long dialog, AccessStamp stamp) {
        ServerAccess state = access(account);
        if (!accessStamp(account, dialog).equals(stamp) || !state.denied.remove(dialog)) return false;
        state.leftOnly.remove(dialog);
        recordGrant(state, dialog);
        saveDenied(account, state);
        return true;
    }

    public static final class MembershipRequest {
        private final int account;
        private final ServerAccess owner;
        private final long order;

        private MembershipRequest(int account, ServerAccess owner) {
            this.account = account;
            this.owner = owner;
            order = ++owner.operation;
        }

        public boolean isCurrent(long channelId) {
            synchronized (NativeFeedSources.class) {
                return channelId > 0 && owner.user != 0 && access(account) == owner
                        && owner.membershipChanges.getOrDefault(-channelId, 0L) < order;
            }
        }

        public boolean isLatest(long channelId) {
            synchronized (NativeFeedSources.class) {
                return access(account) == owner && owner.membershipChanges.getOrDefault(-channelId, 0L) == order;
            }
        }

        private boolean accept(long channelId, boolean joining) {
            synchronized (NativeFeedSources.class) {
                if (!isCurrent(channelId)) return false;
                owner.membershipChanges.put(-channelId, order);
                if (joining) recordGrant(owner, -channelId);
                return true;
            }
        }

        public boolean left(long channelId) {
            if (!accept(channelId, false)) return false;
            Runnable remove = () -> {
                AccessStamp stamp = accessStamp(account, -channelId);
                if (isLatest(channelId)) TimelineController.onChannelMembershipEnded(account, channelId, stamp);
            };
            if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) remove.run();
            else AndroidUtilities.runOnUIThread(remove);
            return true;
        }

        public boolean joined(TLGen_InputChannel channel) {
            if (channel == null || !accept(channel.channel_id, true)) return false;
            MessagesController.getInstance(account).refreshJoinedFeedChannel(channel, this);
            return true;
        }

        public TLGen_Updates joinedInvite(TLGen_Updates updates) {
            if (updates != null && !updates.chats.isEmpty()) {
                TLGen_Chat chat = updates.chats.get(0);
                if (org.telegram.messenger.ChatObject.isChannel(chat) && !joined(MessagesController.getInputChannel(chat))) return null;
            }
            return updates;
        }

        public boolean canOpenInvite(TLGen_Updates updates) {
            if (updates == null || updates.chats.isEmpty()) return false;
            TLGen_Chat chat = updates.chats.get(0);
            synchronized (NativeFeedSources.class) {
                return access(account) == owner && (!org.telegram.messenger.ChatObject.isChannel(chat) || isLatest(chat.id));
            }
        }
    }

    public static synchronized MembershipRequest beginMembershipRequest(int account) {
        return new MembershipRequest(account, access(account));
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
            boolean sameSelection = sameOwner && previous != null && next != null
                    && previous.id.equals(next.id) && previous.peers.equals(next.peers);
            state.user = user;
            state.session = session;
            state.login = login;
            state.encoded = encoded;
            state.group = next;
            state.id = next == null ? "" : next.id;
            state.name = next == null ? "" : next.name;
            if (!sameSelection) {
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
                TLGen_Chat chat = controller.getChat(peer);
                TLGen_Dialog dialog = controller.getDialog(-peer);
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
    static synchronized boolean selectedContains(int account, long peer) {
        FeedGroups.Group group = state(account).group;
        return group != null && group.peers.contains(peer);
    }

    static boolean knownUnavailable(int account, long peer) {
        if (isServerDenied(account, -peer)) return true;
        TLGen_Chat chat = MessagesController.getInstance(account).getChat(peer);
        return chat != null && (chat.left || org.telegram.messenger.ChatObject.isKickedFromChat(chat));
    }

    static synchronized boolean needsSourceSelection(int account) {
        State s = state(account);
        if (s.group == null) return true;
        if (!s.dialogs.isEmpty()) return false;
        if (s.catalogTried && s.catalogWaiters == null) return true;
        for (long peer : s.group.peers) {
            TLGen_Chat chat = MessagesController.getInstance(account).getChat(peer);
            if ((chat == null || chat.min) && !knownUnavailable(account, peer)) return false;
        }
        return true;
    }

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
            TLGen_Chat chat = mc.getChat(peer);
            if (chat == null || chat.min) missing.add(peer);
        }
        if (missing.isEmpty()) return false;
        long epoch = s.epoch;
        long user = s.user, session = s.session;
        int login = s.login;
        s.catalogTried = true;
        ArrayList<Consumer<Boolean>> waiters = new ArrayList<>();
        s.catalogWaiters = waiters;
        if (onReady != null) s.catalogWaiters.add(onReady);
        if (!FeedData.loadCatalog(MessagesStorage.getInstance(account), missing, (found, failed) -> {
            State current = state(account);
            if (current != s || current.epoch != epoch) {
                if (current.user == user && current.login == login && current.session == session) {
                    for (Consumer<Boolean> waiter : waiters) waiter.accept(false);
                }
                return;
            }
            current.catalogWaiters = null;
            current.catalogTried = !failed;
            if (!failed) {
                long previous = current.generation;
                for (long peer : missing) {
                    FeedData.Subscription row = found.get(peer);
                    TLGen_Chat live = mc.getChat(peer);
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
