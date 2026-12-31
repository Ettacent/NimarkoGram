// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import app.nimarkogram.messenger.notifications.InAppNotifications;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

final class FeedStartupCache implements NotificationCenter.NotificationCenterDelegate {
    private static final int[] INVALIDATION_EVENTS = {
            NotificationCenter.appDidLogout, NotificationCenter.chatInfoCantLoad,
            NotificationCenter.replaceMessagesObjects, NotificationCenter.updateMessageMedia,
            NotificationCenter.messagesDeleted, NotificationCenter.historyCleared,
            NotificationCenter.removeAllMessagesFromDialog, NotificationCenter.didUpdateReactions
    };

    record Ready(ChannelHistoryLoader.ChannelEnumeration channels, ChannelHistoryLoader.OlderPage page,
                 ArrayList<MessageObject> rows, Map<Long, NativeFeedSources.AccessStamp> access) {}

    private static final class Entry {
        final String id;
        final Set<Long> dialogs;
        final Set<Long> anchorDialogs;
        final Map<Long, NativeFeedSources.AccessStamp> access = new HashMap<>();
        final TimelineController.SavedScrollPosition anchor;
        Ready ready;
        Consumer<Ready> waiter;
        Runnable onReady;
        volatile boolean discarded;

        Entry(UserConfig user, FeedGroups.Group group, NativeFeedSources.Snapshot selected) {
            id = group.id;
            dialogs = dialogIds(group);
            anchorDialogs = selected != null && dialogs.containsAll(selected.dialogs()) ? selected.dialogs() : dialogs;
            anchor = FeedViewportCheckpoint.read(user, id, anchorDialogs);
        }

        boolean usesFilteredCheckpoint() {
            return anchorDialogs.size() < dialogs.size();
        }
    }

    private final TimelineController controller;
    private final ChannelHistoryLoader loader;
    private final int account;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();
    private final ArrayDeque<Entry> queued = new ArrayDeque<>();
    private Entry reading;
    private long userId, session;
    private int login;
    private boolean started, observing;

    FeedStartupCache(TimelineController controller, ChannelHistoryLoader loader) {
        this.controller = controller;
        this.loader = loader;
        account = controller.currentAccount;
    }

    void start() {
        if (started && ownsAccount()) return;
        clear();
        UserConfig user = UserConfig.getInstance(account);
        if (account != UserConfig.selectedAccount || !user.isClientActivated()) return;
        userId = user.getClientUserId();
        session = InAppNotifications.session(account);
        login = user.loginTime;
        FeedGroups groups = FeedStore.load(user);
        FeedGroups.Group selected = groups.find(groups.selected);
        if (selected == null) return;

        started = true;
        int index = groups.groups.indexOf(selected);
        int count = groups.groups.size();
        enqueue(user, selected, resolvedSelection(selected));
        if (count > 1) enqueue(user, groups.groups.get((index + 1) % count), null);
        if (count > 2) enqueue(user, groups.groups.get((index + count - 1) % count), null);
        observe(true);
        readNext();
    }

    private NativeFeedSources.Snapshot resolvedSelection(FeedGroups.Group selected) {
        NativeFeedSources.Snapshot current = NativeFeedSources.snapshot(account);
        if (!selected.id.equals(current.id()) || current.dialogs().isEmpty()) return null;
        for (long peer : selected.peers) {
            if (current.dialogs().contains(-peer)) continue;
            TLGen_Chat chat = MessagesController.getInstance(account).getChat(peer);
            if ((chat == null || chat.min) && !NativeFeedSources.knownUnavailable(account, peer)) return null;
        }
        return current;
    }

    private void enqueue(UserConfig user, FeedGroups.Group group, NativeFeedSources.Snapshot selected) {
        Entry entry = new Entry(user, group, selected);
        for (long dialog : entry.dialogs) {
            entry.access.put(dialog, NativeFeedSources.accessStamp(account, dialog));
        }
        entries.put(entry.id, entry);
        queued.addLast(entry);
    }

    private boolean ownsAccount() {
        return userId != 0 && account == UserConfig.selectedAccount
                && UserConfig.getInstance(account).loginTime == login
                && InAppNotifications.isCurrent(account, userId, session);
    }

    private boolean live(Entry entry) {
        if (!ownsAccount() || entries.get(entry.id) != entry) return false;
        for (NativeFeedSources.AccessStamp stamp : entry.access.values()) {
            if (!stamp.equals(NativeFeedSources.accessStamp(account, stamp.dialog()))) return false;
        }
        return true;
    }

    boolean takeOrWait(String id, TimelineController.SavedScrollPosition anchor, Consumer<Ready> use) {
        Entry entry = entries.get(id);
        if (entry == null || !live(entry) || !samePosition(entry.anchor, anchor)) return false;
        FeedGroups.Group current = FeedStore.load(UserConfig.getInstance(account)).find(id);
        if (current == null || !entry.dialogs.equals(dialogIds(current))) return false;
        if (entry.usesFilteredCheckpoint() && !entry.anchorDialogs.equals(
                TimelineSourceConfig.getInstance(account).snapshot().getCategoryChannels())) return false;

        entry.waiter = use;
        if (entry.ready != null) {
            deliver(entry, entry.ready);
        } else if (queued.remove(entry)) {
            queued.addFirst(entry);
            readNext();
        }
        return true;
    }

    void whenSelectedReady(Runnable callback) {
        Entry entry = getSelectedEntry();
        if (entry == null) return;
        if (entry.ready != null) callback.run();
        else entry.onReady = callback;
    }

    boolean hasReadySelectedPage() {
        Entry entry = getSelectedEntry();
        return entry != null && entry.ready != null;
    }

    private Entry getSelectedEntry() {
        if (entries.isEmpty() || !ownsAccount()) return null;
        UserConfig user = UserConfig.getInstance(account);
        FeedGroups groups = FeedStore.load(user);
        FeedGroups.Group current = groups.find(groups.selected);
        if (current == null) return null;
        Entry entry = entries.get(current.id);
        return entry != null && live(entry) && entry.dialogs.equals(dialogIds(current))
                && (!entry.usesFilteredCheckpoint() || entry.anchorDialogs.equals(NativeFeedSources.dialogs(account)))
                && samePosition(entry.anchor, FeedViewportCheckpoint.read(user, current.id, entry.anchorDialogs)) ? entry : null;
    }

    private void readNext() {
        if (reading != null || queued.isEmpty() || !ownsAccount()) return;
        final Entry entry = queued.removeFirst();
        reading = entry;
        if (!MessagesStorage.getInstance(account).getStorageQueue().postRunnable(() -> {
            if (entry.discarded) {
                AndroidUtilities.runOnUIThread(() -> readFinished(entry, null, null));
                return;
            }
            var channels = loader.enumerateCachedChannels(entry.dialogs);
            var page = channels.failed ? null : loader.loadLocalViewport(channels.included, entry.anchor);
            AndroidUtilities.runOnUIThread(() -> readFinished(entry, channels, page));
        })) {
            readFinished(entry, null, null);
        }
    }

    private void readFinished(Entry entry, ChannelHistoryLoader.ChannelEnumeration channels,
                              ChannelHistoryLoader.OlderPage page) {
        if (reading != entry) return;
        reading = null;
        if (!live(entry) || page == null) {
            deliver(entry, null);
        } else {
            controller.prepareStartupRows(channels, page, entry.access, () -> live(entry),
                    () -> deliver(entry, null),
                    rows -> deliver(entry, rows.isEmpty() ? null : new Ready(channels, page, rows, entry.access)));
        }
        AndroidUtilities.runOnUIThread(this::readNext);
    }

    private void deliver(Entry entry, Ready ready) {
        if (entries.get(entry.id) != entry) return;
        if (ready != null && !ownsAccount()) ready = null;
        Consumer<Ready> waiter = entry.waiter;
        if (waiter != null || ready == null) {
            entries.remove(entry.id);
            if (entries.isEmpty()) observe(false);
        } else {
            entry.ready = ready;
        }
        Runnable onReady = entry.onReady;
        entry.onReady = null;
        if (waiter != null) waiter.accept(ready);
        else if (ready != null && onReady != null) onReady.run();
    }

    void clear() {
        ArrayList<Entry> discarded = new ArrayList<>(entries.values());
        entries.clear();
        queued.clear();
        reading = null;
        started = false;
        observe(false);
        for (Entry entry : discarded) notifyMiss(entry);
    }

    private void observe(boolean enable) {
        if (observing == enable) return;
        observing = enable;
        NotificationCenter center = NotificationCenter.getInstance(account);
        for (int event : INVALIDATION_EVENTS) {
            if (enable) center.addObserver(this, event);
            else center.removeObserver(this, event);
        }
    }

    @Override public void didReceivedNotification(int id, int fromAccount, Object... args) {
        if (fromAccount != account) return;
        if (id == NotificationCenter.appDidLogout || !ownsAccount()) {
            clear();
            return;
        }
        long dialog = affectedDialog(id, args);
        if (dialog == 0) return;
        Iterator<Entry> iterator = entries.values().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next();
            if (!entry.dialogs.contains(dialog)) continue;
            iterator.remove();
            queued.remove(entry);
            notifyMiss(entry);
        }
        if (entries.isEmpty()) observe(false);
    }

    private static long affectedDialog(int event, Object[] args) {
        if (event == NotificationCenter.updateMessageMedia) {
            return args.length > 0 && args[0] instanceof TLRPC.Message message
                    ? MessageObject.getDialogId(message) : 0;
        }
        if (event == NotificationCenter.messagesDeleted) {
            if (args.length < 3 || Boolean.TRUE.equals(args[2]) || !(args[1] instanceof Long channel)) return 0;
            return channel > 0 ? -channel : channel;
        }
        if (event == NotificationCenter.replaceMessagesObjects && args.length > 2
                && Boolean.TRUE.equals(args[2])) return 0;
        if (args.length == 0 || !(args[0] instanceof Long dialog)) return 0;
        if (event == NotificationCenter.chatInfoCantLoad) {
            return dialog > 0 && args.length > 1 && args[1] instanceof Integer reason
                    && reason >= 0 && reason <= 2 ? -dialog : 0;
        }
        return dialog;
    }

    private static void notifyMiss(Entry entry) {
        entry.discarded = true;
        Consumer<Ready> waiter = entry.waiter;
        if (waiter != null) AndroidUtilities.runOnUIThread(() -> waiter.accept(null));
    }

    private static Set<Long> dialogIds(FeedGroups.Group group) {
        HashSet<Long> dialogs = new HashSet<>(group.peers.size());
        for (long peer : group.peers) dialogs.add(-peer);
        return dialogs;
    }

    private static boolean samePosition(TimelineController.SavedScrollPosition a,
                                        TimelineController.SavedScrollPosition b) {
        return a == b || a != null && b != null && a.dialogId == b.dialogId
                && a.messageId == b.messageId && a.offsetTop == b.offsetTop;
    }
}
