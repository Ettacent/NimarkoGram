/* Copyright (C) 2026 Ettacent */
package org.telegram.ui.Stories;

import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.RequestDelegate;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class StoryBlocklist {
    private static final int PAGE_SIZE = 100;
    private static final int REQUEST_TIMEOUT = 20000;
    private final int account;
    private final Set<Long> entries;
    private final Runnable changed;
    private final HashMap<Long, Boolean> updates = new HashMap<>();
    private final HashMap<Long, Boolean> mainUpdates = new HashMap<>();
    private long owner;
    private long session = -1;
    private boolean complete;
    private boolean mainComplete;
    private boolean failed;
    private boolean refreshPending;
    private Request pending;
    private Read read;
    private Write write;

    StoryBlocklist(int account, Set<Long> entries, Runnable changed) {
        this.account = account;
        this.entries = entries;
        this.changed = changed;
    }

    private static final class Read {
        final HashSet<Long> ids = new HashSet<>();
        int count = -1;
        int offset;
        boolean invalid;
        boolean retried;
    }

    private static final class Write {
        final Map<Long, Boolean> edits;
        final Utilities.Callback<Boolean> callback;
        final HashSet<Long> updated = new HashSet<>();
        final ArrayDeque<Long> queue = new ArrayDeque<>();
        boolean verifying;
        boolean main;

        Write(Map<Long, Boolean> edits, Utilities.Callback<Boolean> callback) {
            this.edits = new HashMap<>(edits);
            for (Map.Entry<Long, Boolean> edit : this.edits.entrySet()) {
                if (edit.getValue()) queue.addFirst(edit.getKey());
                else queue.addLast(edit.getKey());
            }
            this.callback = callback;
        }
    }

    private final class Request implements RequestDelegate, Runnable {
        final long user = owner;
        final Utilities.Callback<TLObject> result;
        int id;

        Request(Utilities.Callback<TLObject> result) {
            this.result = result;
        }

        @Override public void run(TLObject response, TLRPC.TL_error error) {
            AndroidUtilities.runOnUIThread(() -> finish(error == null ? response : null, false));
        }

        @Override public void run() {
            finish(null, true);
        }

        void finish(TLObject response, boolean timeout) {
            if (pending != this) return;
            pending = null;
            AndroidUtilities.cancelRunOnUIThread(this);
            if (timeout && id > 0) ConnectionsManager.getInstance(account).cancelRequest(id, true);
            if (user != currentOwner() || session != InAppNotifications.session(account)) {
                clear();
                return;
            }
            result.run(response);
        }
    }

    private long currentOwner() {
        return UserConfig.getInstance(account).getClientUserId();
    }

    private boolean validOwner() {
        long user = currentOwner();
        long current = InAppNotifications.session(account);
        if (owner != user || current != session) {
            clear();
            owner = user;
            session = current;
        }
        return owner != 0;
    }

    private void request(TLMethod<?> query, Utilities.Callback<TLObject> callback) {
        Request operation = new Request(callback);
        pending = operation;
        AndroidUtilities.runOnUIThread(operation, REQUEST_TIMEOUT);
        try {
            operation.id = ConnectionsManager.getInstance(account).sendRequest(query, operation);
            if (operation.id <= 0) operation.finish(null, false);
        } catch (RuntimeException error) {
            operation.finish(null, false);
        }
    }

    private void cancelRequest() {
        Request previous = pending;
        pending = null;
        if (previous != null) {
            AndroidUtilities.cancelRunOnUIThread(previous);
            if (previous.id > 0) ConnectionsManager.getInstance(account).cancelRequest(previous.id, true);
        }
    }

    void clear() {
        Write interrupted = write;
        boolean sameAccount = owner != 0 && owner == currentOwner() && session == InAppNotifications.session(account);
        cancelRequest();
        read = null;
        write = null;
        complete = mainComplete = refreshPending = false;
        failed = sameAccount;
        owner = sameAccount ? owner : 0;
        entries.clear();
        updates.clear();
        mainUpdates.clear();
        if (sameAccount) {
            changed.run();
            if (interrupted != null) interrupted.callback.run(false);
        }
    }

    boolean ready() {
        return validOwner() && complete && !failed && read == null && write == null;
    }

    boolean loaded() {
        return validOwner() && complete;
    }

    boolean loading() {
        return read != null;
    }

    boolean saving() {
        return write != null;
    }

    boolean hasError() {
        return failed;
    }

    void load(boolean refresh) {
        if (!validOwner() || read != null) return;
        if (write != null) {
            refreshPending |= refresh;
            return;
        }
        if (!refresh && complete && !failed) return;
        beginRead();
    }

    private void beginRead() {
        failed = false;
        read = new Read();
        changed.run();
        nextPage();
    }

    private void nextPage() {
        if (read == null) return;
        TLMethod_contacts_getBlocked query = new TLMethod_contacts_getBlocked();
        query.my_stories_from = true;
        query.offset = read.offset;
        query.limit = PAGE_SIZE;
        request(query, this::onPage);
    }

    private void onPage(TLObject response) {
        if (!(response instanceof TLGen_contacts_Blocked_blocked) && !(response instanceof TLGen_contacts_Blocked_blockedSlice)) {
            failRead();
            return;
        }
        TLGen_contacts_Blocked page = (TLGen_contacts_Blocked) response;
        boolean slice = page instanceof TLGen_contacts_Blocked_blockedSlice;
        if (slice && (page.count < 0 || read.count >= 0 && read.count != page.count)) read.invalid = true;
        if (slice) read.count = page.count;
        for (TLGen_PeerBlocked item : page.blocked) {
            long id = item == null || item.peer_id == null ? 0 : DialogObject.getPeerDialogId(item.peer_id);
            if (id == 0 || !read.ids.add(id)) read.invalid = true;
        }
        read.offset += page.blocked.size();
        if (read.count >= 0 && (read.offset > read.count || !slice && read.offset != read.count
                || page.blocked.isEmpty() && read.offset < read.count)) read.invalid = true;
        if (read.invalid) {
            if (read.retried) {
                failRead();
            } else {
                read = new Read();
                read.retried = true;
                nextPage();
            }
            return;
        }
        MessagesController controller = MessagesController.getInstance(account);
        controller.putUsers(page.users, false);
        controller.putChats(page.chats, false);
        if (slice && read.offset < read.count) {
            nextPage();
            return;
        }
        for (long id : entries) if (!read.ids.contains(id)) updateFull(id, false);
        for (long id : read.ids) updateFull(id, true);
        entries.clear();
        entries.addAll(read.ids);
        updates.clear();
        read = null;
        complete = true;
        if (write == null) {
            changed.run();
        } else if (write.verifying) {
            finishWrite(matchesSelection());
        } else {
            write.updated.clear();
            sendChanges();
        }
    }

    private void failRead() {
        read = null;
        failed = true;
        if (write != null) finishWrite(false);
        else changed.run();
    }

    boolean blocked(long id, boolean fallback) {
        if (!validOwner()) return fallback;
        if (complete) return entries.contains(id);
        Boolean update = updates.get(id);
        return update != null ? update : fallback;
    }

    boolean mainBlocked(long id, boolean fallback) {
        if (!validOwner()) return fallback;
        Boolean update = mainUpdates.get(id);
        return update != null ? update : !mainComplete && fallback;
    }

    private void updateFull(long id, boolean blocked) {
        if (id <= 0) return;
        TLGen_UserFull full = MessagesController.getInstance(account).getUserFull(id);
        if (full != null) full.blocked_my_stories_from = blocked;
    }

    private void updateMain(long id, boolean blocked) {
        mainUpdates.put(id, blocked);
        if (write != null && write.main && write.edits.containsKey(id)) write.updated.add(id);
    }

    void receivedMainPage(TLGen_contacts_Blocked page, boolean reset) {
        if (!validOwner() || page == null || page.blocked == null) return;
        if (reset && (page instanceof TLGen_contacts_Blocked_blocked || page.count == page.blocked.size())) {
            mainComplete = true;
            mainUpdates.clear();
        } else if (!reset) {
            LongSparseIntArray loaded = MessagesController.getInstance(account).blockePeers;
            if (loaded != null && (page instanceof TLGen_contacts_Blocked_blocked || loaded.size() == page.count)) {
                mainComplete = true;
                mainUpdates.clear();
                for (int i = 0; i < loaded.size(); i++) mainUpdates.put(loaded.keyAt(i), true);
            }
        }
        for (TLGen_PeerBlocked item : page.blocked) {
            if (item != null && item.peer_id != null) mainUpdates.put(DialogObject.getPeerDialogId(item.peer_id), true);
        }
        changed.run();
    }

    void receivedMain(long id, boolean blocked) {
        if (!validOwner() || id == 0) return;
        updateMain(id, blocked);
        changed.run();
    }

    void received(long id, boolean blocked, boolean mainBlocked) {
        if (!validOwner() || id == 0) return;
        updateMain(id, mainBlocked);
        received(id, blocked);
    }

    private void put(long id, boolean blocked) {
        updateFull(id, blocked);
        if (!complete) updates.put(id, blocked);
        if (blocked) entries.add(id);
        else entries.remove(id);
    }

    void received(long id, boolean blocked) {
        if (!validOwner() || id == 0) return;
        put(id, blocked);
        if (read != null) read.invalid = true;
        if (write != null && !write.main && write.edits.containsKey(id)) write.updated.add(id);
        changed.run();
    }

    void save(Set<Long> selected, Utilities.Callback<Boolean> callback) {
        if (!ready() || selected == null) {
            callback.run(false);
            return;
        }
        HashMap<Long, Boolean> edits = new HashMap<>();
        for (long id : selected) if (!entries.contains(id)) edits.put(id, true);
        for (long id : entries) if (!selected.contains(id)) edits.put(id, false);
        saveChanges(edits, callback);
    }

    void saveChanges(Map<Long, Boolean> edits, Utilities.Callback<Boolean> callback) {
        if (!ready() || edits == null) {
            callback.run(false);
            return;
        }
        if (edits.isEmpty()) {
            callback.run(true);
            return;
        }
        for (Long id : edits.keySet()) {
            if (id == null || id == 0 || id == owner || edits.get(id) == null) {
                callback.run(false);
                return;
            }
        }
        write = new Write(edits, callback);
        if (edits.size() == 1) sendChanges();
        else beginRead();
    }

    void set(long id, boolean block, Utilities.Callback<Boolean> callback) {
        set(id, block, false, callback);
    }

    void setMain(long id, boolean block, Utilities.Callback<Boolean> callback) {
        set(id, block, true, callback);
    }

    private void set(long id, boolean block, boolean main, Utilities.Callback<Boolean> callback) {
        if (!validOwner() || id == 0 || id == owner || main && id < 0 || write != null) {
            callback.run(false);
            return;
        }
        if (read != null) {
            cancelRequest();
            read = null;
            refreshPending = true;
        }
        write = new Write(java.util.Collections.singletonMap(id, block), callback);
        write.main = main;
        sendChanges();
    }

    private TLGen_InputPeer peer(long id) {
        MessagesController controller = MessagesController.getInstance(account);
        if (id == 0 || id == owner || id > 0 && controller.getUser(id) == null
                || id < 0 && controller.getChat(-id) == null) return null;
        TLGen_InputPeer peer = controller.getInputPeer(id);
        return peer instanceof TLGen_InputPeer_inputPeerEmpty ? null : peer;
    }

    private boolean matchesSelection() {
        for (Map.Entry<Long, Boolean> edit : write.edits.entrySet()) {
            if (entries.contains(edit.getKey()) != edit.getValue()) return false;
        }
        return true;
    }

    private void sendChanges() {
        for (long id : write.queue) {
            if (peer(id) == null) {
                finishWrite(false);
                return;
            }
        }
        nextChange();
    }

    private void nextChange() {
        if (write.queue.isEmpty()) {
            if (refreshPending || !matchesSelection()) {
                refreshPending = false;
                write.verifying = true;
                beginRead();
            } else {
                finishWrite(true);
            }
            return;
        }
        long id = write.queue.removeFirst();
        boolean block = write.edits.get(id);
        TLGen_InputPeer peer = peer(id);
        if (peer == null) {
            finishWrite(false);
            return;
        }
        TLMethod<?> command;
        if (block) {
            TLMethod_contacts_block req = new TLMethod_contacts_block();
            req.my_stories_from = !write.main;
            req.id = peer;
            command = req;
        } else {
            TLMethod_contacts_unblock req = new TLMethod_contacts_unblock();
            req.my_stories_from = !write.main;
            req.id = peer;
            command = req;
        }
        write.updated.remove(id);
        request(command, response -> {
            if (!(TLGen_Bool.boolTrue.is(response))) {
                finishWrite(false);
                return;
            }
            if (write.main) {
                if (write.updated.contains(id) && mainBlocked(id, !block) != block) {
                    MessagesController.getInstance(account).refreshViewerBlocks();
                    finishWrite(false);
                    return;
                }
                mainUpdates.put(id, block);
                MessagesController.getInstance(account).applyStoryViewerBlock(id, block);
                finishWrite(true);
                return;
            }
            if (!write.updated.contains(id)) put(id, block);
            nextChange();
        });
    }

    private void finishWrite(boolean success) {
        Write operation = write;
        write = null;
        boolean reload = refreshPending || !operation.main && !success && !failed && !operation.verifying;
        refreshPending = false;
        changed.run();
        operation.callback.run(success);
        if (reload) load(true);
    }
}
