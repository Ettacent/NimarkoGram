// Modifications Copyright (C) 2026 Ettacent
package app.nimarkogram.messenger.feed;

import org.telegram.tlgen.*;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.HashSet;

public class ChannelSubscriptionRegistry implements NotificationCenter.NotificationCenterDelegate {

    public interface Listener {
        void onFeedChannelsChanged(HashSet<Long> added, HashSet<Long> removed);
    }

    private static final ChannelSubscriptionRegistry[] instances = new ChannelSubscriptionRegistry[UserConfig.MAX_ACCOUNT_COUNT];
    private static final Object[] locks = new Object[UserConfig.MAX_ACCOUNT_COUNT];

    static {
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            locks[i] = new Object();
        }
    }

    public static ChannelSubscriptionRegistry getInstance(int num) {
        ChannelSubscriptionRegistry local = instances[num];
        if (local == null) {
            synchronized (locks[num]) {
                local = instances[num];
                if (local == null) {
                    instances[num] = local = new ChannelSubscriptionRegistry(num);
                }
            }
        }
        return local;
    }



    public final int currentAccount;

    private final HashSet<Long> channelIds = new HashSet<>();
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private boolean built;
    private ChannelSubscriptionRegistry(int currentAccount) {
        this.currentAccount = currentAccount;
    }

    private static final int[] CHANNEL_EVENTS = {
            NotificationCenter.dialogsNeedReload, NotificationCenter.channelRightsUpdated,
            NotificationCenter.chatInfoDidLoad, NotificationCenter.blockedUsersDidLoad,
            NotificationCenter.peerSettingsDidLoad, NotificationCenter.updateInterfaces
    };

    private void observe(boolean active) {
        NotificationCenter center = NotificationCenter.getInstance(currentAccount);
        for (int event : CHANNEL_EVENTS) {
            if (active) center.addObserver(this, event);
            else center.removeObserver(this, event);
        }
        NotificationCenter global = NotificationCenter.getGlobalInstance();
        if (active) global.addObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
        else global.removeObserver(this, NotificationCenter.nimarkoChatProtectionChanged);
    }

    void reset() {
        channelIds.clear();
        built = false;
        if (!listeners.isEmpty()) ensureBuilt();
    }

    public void addListener(Listener listener) {
        if (listeners.contains(listener)) return;
        if (listeners.isEmpty()) observe(true);
        listeners.add(listener);
        ensureBuilt();
    }

    public void removeListener(Listener listener) {
        if (listeners.remove(listener) && listeners.isEmpty()) {
            observe(false);
            reset();
        }
    }

    public HashSet<Long> getChannelIds() {
        ensureBuilt();
        return new HashSet<>(channelIds);
    }

    public boolean isMember(long dialogId) {
        ensureBuilt();
        return channelIds.contains(dialogId);
    }

    private void ensureBuilt() {
        if (!built) {
            built = true;
            rebuild(false);
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.nimarkoChatProtectionChanged) {
            if (args.length > 0 && args[0] instanceof Integer changed && (changed < 0 || changed == currentAccount)) {
                TimelineController.sourcesChanged(currentAccount);
            }
            return;
        }
        if (account != currentAccount) return;
        if (id == NotificationCenter.updateInterfaces && args.length > 0 && args[0] instanceof Integer mask) {
            if ((mask & MessagesController.UPDATE_MASK_MESSAGE_FILTERS) != 0) {
                TimelineController.sourcesChanged(account);
                return;
            }
            if (mask != 0 && (mask & (MessagesController.UPDATE_MASK_CHAT | MessagesController.UPDATE_MASK_CHAT_MEMBERS
                    | MessagesController.UPDATE_MASK_CHAT_NAME)) == 0) return;
        }
        if (id == NotificationCenter.blockedUsersDidLoad || TimelineSourceConfig.getInstance(account).refresh()) {
            TimelineController.sourcesChanged(account);
        } else {
            rebuild(true);
        }
    }

    private void rebuild(boolean notify) {
        HashSet<Long> current = new HashSet<>();
        for (long did : TimelineSourceConfig.getInstance(currentAccount).snapshot().getCategoryChannels()) {
            MessagesController controller = MessagesController.getInstance(currentAccount);
            TLGen_Dialog dialog = controller.dialogs_dict.get(did);
            if (PostAdmission.channel(currentAccount, controller.getChat(-did), dialog != null && dialog.folder_id == 1)) {
                current.add(did);
            }
        }
        built = true;
        HashSet<Long> added = null;
        for (Long id : current) {
            if (!channelIds.contains(id)) {
                if (added == null) {
                    added = new HashSet<>();
                }
                added.add(id);
            }
        }
        HashSet<Long> removed = null;
        for (Long id : channelIds) {
            if (!current.contains(id)) {
                if (removed == null) {
                    removed = new HashSet<>();
                }
                removed.add(id);
            }
        }
        if (added == null && removed == null) {
            return;
        }
        channelIds.clear();
        channelIds.addAll(current);
        if (!notify) {
            return;
        }
        final HashSet<Long> addedFinal = added != null ? added : new HashSet<>();
        final HashSet<Long> removedFinal = removed != null ? removed : new HashSet<>();
        for (int i = listeners.size() - 1; i >= 0; i--) {
            listeners.get(i).onFeedChannelsChanged(addedFinal, removedFinal);
        }
    }
}
