/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import android.os.Bundle;
import android.text.TextUtils;

import androidx.collection.LongSparseArray;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.LaunchActivity;

import app.nimarkogram.messenger.notifications.InAppNotifications;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;

public class SavedMessagesController {

    private final int currentAccount;
    public boolean unsupported;

    private volatile DialogOwner dialogOwner;
    private final class DialogOwner {
        final long session = InAppNotifications.session(currentAccount);
        final long user = UserConfig.getInstance(currentAccount).getClientUserId();
        final int login = UserConfig.getInstance(currentAccount).loginTime;

        boolean current() {
            UserConfig config = UserConfig.getInstance(currentAccount);
            return dialogOwner == this && session == InAppNotifications.session(currentAccount)
                    && login == config.loginTime && user == config.getClientUserId();
        }
    }

    private void ensureDialogOwner() {
        if (!dialogOwner.current()) resetDialogs();
    }

    public SavedMessagesController(int account) {
        this.currentAccount = account;
        dialogOwner = new DialogOwner();
        unsupported = MessagesController.getMainSettings(currentAccount).getBoolean("savedMessagesUnsupported", true);
    }

    void resetDialogs() {
        AndroidUtilities.cancelRunOnUIThread(saveCacheRunnable);
        loadingCache = loadingCacheOnly = dialogsLoading = saving = false;
        while (checkMessagesCallbacks.size() > 0) {
            checkMessagesCallbacks.valueAt(checkMessagesCallbacks.size() - 1).cancel();
        }
        dialogOwner = new DialogOwner();
        allDialogs.clear();
        cachedDialogs.clear();
        loadedDialogs.clear();
        dialogsLoaded = false;
        dialogsCount = 0;
        dialogsCountHidden = 0;
        dialogsEndReached = false;
        loadedCache = true;
        unsupported = true;
    }

    public void cleanup() {
        resetDialogs();
        deleteCache();
        MessagesController.getMainSettings(currentAccount).edit().remove("savedMessagesUnsupported").apply();
    }

    private ArrayList<SavedDialog> cachedDialogs = new ArrayList<>();

    private boolean dialogsLoading, dialogsLoaded;
    public boolean dialogsEndReached;
    private int dialogsCount;
    private int dialogsCountHidden;
    private ArrayList<SavedDialog> loadedDialogs = new ArrayList<>();

    public ArrayList<SavedDialog> allDialogs = new ArrayList<>();
    private void updateAllDialogs(boolean notify) {
        allDialogs.clear();
        HashSet<Long> ids = new HashSet<>();
        for (int i = 0; i < cachedDialogs.size(); ++i) {
            SavedDialog d = cachedDialogs.get(i);
            if (d.pinned && !ids.contains(d.dialogId) && !d.isHidden()) {
                allDialogs.add(d);
                ids.add(d.dialogId);
            }
        }
        for (int i = 0; i < loadedDialogs.size(); ++i) {
            SavedDialog d = loadedDialogs.get(i);
            if (d.pinned && !ids.contains(d.dialogId) && !d.isHidden()) {
                allDialogs.add(d);
                ids.add(d.dialogId);
            }
        }
        ArrayList<SavedDialog> dialogs = new ArrayList<>();
        for (int i = 0; i < loadedDialogs.size(); ++i) {
            SavedDialog d = loadedDialogs.get(i);
            if (!ids.contains(d.dialogId) && !d.isHidden()) {
                dialogs.add(d);
                ids.add(d.dialogId);
            }
        }
        if (!dialogsEndReached) {
            for (int i = 0; i < cachedDialogs.size(); ++i) {
                SavedDialog d = cachedDialogs.get(i);
                if (!ids.contains(d.dialogId) && !d.isHidden()) {
                    dialogs.add(d);
                    ids.add(d.dialogId);
                }
            }
        }
        Collections.sort(dialogs, (d1, d2) -> d2.getDate() - d1.getDate());
        allDialogs.addAll(dialogs);
        if (notify) {
            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.savedMessagesDialogsUpdate);
            if (!hasDialogs() && MessagesController.getInstance(currentAccount).savedViewAsChats) {
                MessagesController.getInstance(currentAccount).setSavedViewAs(false);
            }
        }
    }

    public boolean isLoading() {
        ensureDialogOwner();
        return dialogsLoading;
    }

    public int getAllCount() {
        ensureDialogOwner();
        if (dialogsEndReached) {
            return allDialogs.size();
        }
        if (dialogsLoaded) {
            return dialogsCount - dialogsCountHidden;
        }
        return cachedDialogs.size();
    }

    public boolean hasDialogs() {
        if (getAllCount() <= 0) return false;
        final long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        if (allDialogs.size() == 1 && allDialogs.get(0).dialogId == selfId) {
            return false;
        }
        return true;
    }

    public int getLoadedCount() {
        ensureDialogOwner();
        return loadedDialogs.size();
    }

    public int getPinnedCount() {
        ensureDialogOwner();
        int count = 0;
        for (int i = 0; i < allDialogs.size(); ++i) {
            if (allDialogs.get(i).pinned) {
                count++;
            }
        }
        return count;
    }

    public SavedDialog findSavedDialog(long did) {
        ensureDialogOwner();
        return findSavedDialog(allDialogs, did);
    }

    public SavedDialog findSavedDialog(ArrayList<SavedDialog> dialogs, long did) {
        for (int i = 0; i < dialogs.size(); ++i) {
            SavedDialog d = dialogs.get(i);
            if (d.dialogId == did) {
                return d;
            }
        }
        return null;
    }

    public ArrayList<SavedDialog> searchDialogs(String q) {
        ensureDialogOwner();
        ArrayList<SavedDialog> result = new ArrayList<>();
        if (TextUtils.isEmpty(q)) return result;
        String lq = AndroidUtilities.translitSafe(q.toLowerCase());
        for (int i = 0; i < allDialogs.size(); ++i) {
            SavedDialog d = allDialogs.get(i);
            final String name;
            String name2 = null;
            if (d.dialogId == UserObject.ANONYMOUS) {
                name = LocaleController.getString(R.string.AnonymousForward);
            } else if (d.dialogId == UserConfig.getInstance(currentAccount).getClientUserId()) {
                name = LocaleController.getString(R.string.MyNotes);
                name2 = LocaleController.getString(R.string.SavedMessages);
            } else if (d.dialogId >= 0) {
                TLGen_User user = MessagesController.getInstance(currentAccount).getUser(d.dialogId);
                name = UserObject.getUserName(user);
            } else {
                TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-d.dialogId);
                name = chat != null ? chat.title : "";
            }
            if (name == null) continue;
            String lname = AndroidUtilities.translitSafe(name.toLowerCase());
            if (lname.startsWith(lq) || lname.contains(" " + lq)) {
                result.add(d);
            } else if (name2 != null) {
                lname = AndroidUtilities.translitSafe(name2.toLowerCase());
                if (lname.startsWith(lq) || lname.contains(" " + lq)) {
                    result.add(d);
                }
            }
        }
        return result;
    }

    public int getMessagesCount(long dialogId) {
        ensureDialogOwner();
        for (int i = 0; i < allDialogs.size(); ++i) {
            SavedDialog d = allDialogs.get(i);
            if (d.dialogId == dialogId)
                return d.messagesCount;
        }
        return 0;
    }

    public boolean containsDialog(long dialogId) {
        ensureDialogOwner();
        for (int i = 0; i < allDialogs.size(); ++i) {
            SavedDialog d = allDialogs.get(i);
            if (d.dialogId == dialogId)
                return true;
        }
        return false;
    }

    public void preloadDialogs(boolean cache) {
        ensureDialogOwner();
        if (!dialogsLoaded) {
            loadDialogs(cache);
        }
    }

    public void loadDialogs(boolean onlyCache) {
        ensureDialogOwner();
        final DialogOwner owner = dialogOwner;
        if (owner.user == 0) return;
        loadingCacheOnly = onlyCache;
        if (dialogsLoading || dialogsEndReached || loadingCache) {
            return;
        }
        if (!loadedCache) {
            loadCache(() -> loadDialogs(false));
            return;
        } else if (onlyCache) return;
        dialogsLoading = true;

        TLMethod_messages_getSavedDialogs req = new TLMethod_messages_getSavedDialogs();
        SavedDialog lastDialog = loadedDialogs.isEmpty() ? null : loadedDialogs.get(loadedDialogs.size() - 1);

        if (lastDialog != null) {
            req.offset_id = lastDialog.top_message_id;
            req.offset_date = lastDialog.getDate();
            req.offset_peer = MessagesController.getInstance(currentAccount).getInputPeer(lastDialog.dialogId);
        } else {
            req.offset_id = Integer.MAX_VALUE;
            req.offset_date = 0;
            req.offset_peer = new TLGen_InputPeer_inputPeerEmpty();
        }
        req.limit = 20;
        final ArrayList<SavedDialog> expectedDialogs = new ArrayList<>();
        expectedDialogs.addAll(allDialogs.subList(
            Math.min(loadedDialogs.size(), allDialogs.size()),
            Math.min(loadedDialogs.size() + req.limit, allDialogs.size())
        ));
        for (int i = 0; i < expectedDialogs.size(); ++i) {
            SavedDialog d = expectedDialogs.get(i);
            req.hash = MediaDataController.calcHash(req.hash, d.pinned ? 1 : 0);
            req.hash = MediaDataController.calcHash(req.hash, Math.abs(d.dialogId));
            req.hash = MediaDataController.calcHash(req.hash, d.top_message_id);
            req.hash = MediaDataController.calcHash(req.hash, d.getDate());
        }

        ConnectionsManager.getInstance(currentAccount).sendRequest(req, new ConnectionsManager.RequestDelegateWithCancellation() {
            @Override
            public void run(TLObject response, TLRPC.TL_error error) {
                AndroidUtilities.runOnUIThread(() -> applyDialogs(owner, expectedDialogs, response, error));
            }

            @Override
            public void onCancelled() {
                AndroidUtilities.runOnUIThread(() -> {
                    if (owner.current()) dialogsLoading = false;
                });
            }
        });
    }

    private void applyDialogs(DialogOwner owner, ArrayList<SavedDialog> expectedDialogs, TLObject res, TLRPC.TL_error err) {
        if (!owner.current()) return;
        final boolean wasUnsupported = unsupported;
        if (res instanceof TLGen_messages_SavedDialogs_savedDialogs) {
            dialogsLoaded = true;
            TLGen_messages_SavedDialogs_savedDialogs r = (TLGen_messages_SavedDialogs_savedDialogs) res;
            MessagesController.getInstance(currentAccount).putUsers(r.users, false);
            MessagesController.getInstance(currentAccount).putChats(r.chats, false);
            MessagesStorage.getInstance(currentAccount).putUsersAndChats(r.users, r.chats, true, true);
            MessagesStorage.getInstance(currentAccount).putMessages(r.messages, false, true, false, 0, false, ChatActivity.MODE_SAVED, 0);
            for (int i = 0; i < r.dialogs.size(); ++i) {
                SavedDialog d = SavedDialog.fromTL(currentAccount, r.dialogs.get(i), r.messages, true);
                for (int j = 0; j < cachedDialogs.size(); ++j) {
                    if (cachedDialogs.get(j).dialogId == d.dialogId) {
                        d.messagesCount = cachedDialogs.get(j).messagesCount;
                        cachedDialogs.get(j).pinned = d.pinned;
                        break;
                    }
                }
                boolean found = false;
                for (int j = 0; j < loadedDialogs.size(); ++j) {
                    if (loadedDialogs.get(j).dialogId == d.dialogId) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    loadedDialogs.add(d);
                    if (d.isHidden())
                        dialogsCountHidden++;
                }
            }
            dialogsEndReached = true;
            dialogsCount = r.dialogs.size();
            updateAllDialogs(true);
            saveCacheSchedule();
            unsupported = false;
        } else if (res instanceof TLGen_messages_SavedDialogs_savedDialogsSlice) {
            dialogsLoaded = true;
            TLGen_messages_SavedDialogs_savedDialogsSlice r = (TLGen_messages_SavedDialogs_savedDialogsSlice) res;
            MessagesController.getInstance(currentAccount).putUsers(r.users, false);
            MessagesController.getInstance(currentAccount).putChats(r.chats, false);
            MessagesStorage.getInstance(currentAccount).putUsersAndChats(r.users, r.chats, true, true);
            MessagesStorage.getInstance(currentAccount).putMessages(r.messages, false, true, false, 0, false, ChatActivity.MODE_SAVED, 0);
            for (int i = 0; i < r.dialogs.size(); ++i) {
                SavedDialog d = SavedDialog.fromTL(currentAccount, r.dialogs.get(i), r.messages, true);
                for (int j = 0; j < cachedDialogs.size(); ++j) {
                    if (cachedDialogs.get(j).dialogId == d.dialogId) {
                        d.messagesCount = cachedDialogs.get(j).messagesCount;
                        cachedDialogs.get(j).pinned = d.pinned;
                        break;
                    }
                }
                boolean found = false;
                for (int j = 0; j < loadedDialogs.size(); ++j) {
                    if (loadedDialogs.get(j).dialogId == d.dialogId) {
                        found = true;
                        break;
                    }
                }
                if (!found) {
                    loadedDialogs.add(d);
                    if (d.isHidden())
                        dialogsCountHidden++;
                }
            }
            dialogsCount = r.count;
            dialogsEndReached = getPinnedCount() + loadedDialogs.size() >= dialogsCount || r.dialogs.size() == 0;
            updateAllDialogs(true);
            saveCacheSchedule();
            unsupported = false;
        } else if (res instanceof TLGen_messages_SavedDialogs_savedDialogsNotModified) {
            dialogsLoaded = true;
            loadedDialogs.addAll(expectedDialogs);
            dialogsCount = ((TLGen_messages_SavedDialogs_savedDialogsNotModified) res).count;
            dialogsCountHidden = 0;
            for (int i = 0; i < expectedDialogs.size(); ++i) {
                if (expectedDialogs.get(i).isHidden()) {
                    dialogsCountHidden++;
                }
            }

            final boolean oldDialogsEndReached = dialogsEndReached;
            dialogsEndReached = loadedDialogs.size() >= dialogsCount;
            unsupported = false;
            if (dialogsEndReached && !oldDialogsEndReached) {
                updateAllDialogs(true); // just for notify about dialogsEndReached = true
            }
        } else if (err != null) {
            dialogsLoaded = true;
            if ("SAVED_DIALOGS_UNSUPPORTED".equals(err.text)) {
                unsupported = true;
            }
        }
        if (!owner.current()) return;
        if (unsupported != wasUnsupported) {
            MessagesController.getMainSettings(currentAccount).edit().putBoolean("savedMessagesUnsupported", unsupported).apply();
        }

        dialogsLoading = false;
    }

    public boolean updateSavedDialogs(ArrayList<TLRPC.Message> inputMessages) {
        ///
        if (inputMessages == null) {
            return false;
        }
        LongSparseArray<TLRPC.Message> messages = new LongSparseArray<>();
        LongSparseArray<Integer> messagesCount = new LongSparseArray<>();
        HashSet<Long> dialogsCountToCheck = new HashSet<>();
        long self = UserConfig.getInstance(currentAccount).getClientUserId();
        for (int i = 0; i < inputMessages.size(); ++i) {
            TLRPC.Message message = inputMessages.get(i);
            long dialogId = MessageObject.getSavedDialogId(self, message);
            if (dialogId != self && (message.id < 0 || message.send_state != 0 && message.fwd_from != null)) {
                // we might not know does user privacy hide fwd_from.from_id
                continue;
            }
            TLRPC.Message existingMessage = messages.get(dialogId);
            if (existingMessage == null || existingMessage.id < message.id) {
                messages.put(dialogId, message);
            }
            Integer count = messagesCount.get(dialogId);
            messagesCount.put(dialogId, (count == null ? 0 : count) + 1);
        }

        boolean changed = false;
        for (int i = 0; i < messages.size(); ++i) {
            long dialogId = messages.keyAt(i);
            TLRPC.Message message = messages.valueAt(i);
            Integer newMessagesCount = messagesCount.get(dialogId);
            boolean found = false;
            for (int j = 0; j < cachedDialogs.size(); ++j) {
                SavedDialog d = cachedDialogs.get(j);
                if (d.dialogId == dialogId) {
                    found = true;
                    if (d.top_message_id < message.id || message.id < 0 && message.date > d.getDate()) {
                        changed = true;
                        if (d.top_message_id < message.id) {
                            int count = 0;
                            for (int k = 0; k < inputMessages.size(); ++k) {
                                if (inputMessages.get(k).id > d.top_message_id) {
                                    count++;
                                }
                            }
                            d.messagesCount += count;
                        }
                        d.message = new MessageObject(currentAccount, message, false, false);
                        d.top_message_id = d.message.getId();
                    }
                    newMessagesCount = newMessagesCount != null ?
                        Math.max(newMessagesCount, d.messagesCount) :
                        d.messagesCount;
                    break;
                }
            }
            if (!found) {
                SavedDialog d = SavedDialog.fromMessage(currentAccount, message, true);
                if (newMessagesCount != null) {
                    d.messagesCount = newMessagesCount;
                }
                cachedDialogs.add(d);
                changed = true;
            }
            found = false;
            for (int j = 0; j < loadedDialogs.size(); ++j) {
                SavedDialog d = loadedDialogs.get(j);
                if (d.dialogId == dialogId) {
                    found = true;
                    if (d.top_message_id < message.id || message.id < 0 && message.date > d.getDate()) {
                        changed = true;
                        if (d.top_message_id < message.id) {
                            int count = 0;
                            for (int k = 0; k < inputMessages.size(); ++k) {
                                if (inputMessages.get(k).id > d.top_message_id) {
                                    count++;
                                }
                            }
                            d.messagesCount += count;
                        }
                        d.message = new MessageObject(currentAccount, message, false, false);
                        d.top_message_id = d.message.getId();
                    }
                    newMessagesCount = newMessagesCount != null ?
                        Math.max(newMessagesCount, d.messagesCount) :
                        d.messagesCount;
                    break;
                }
            }
            if (!found /*&& forumDialogId == 0*/) {
                SavedDialog d = SavedDialog.fromMessage(currentAccount, message, true);
                if (newMessagesCount != null) {
                    d.messagesCount = newMessagesCount;
                }
                loadedDialogs.add(d);
                changed = true;
            }
        }
        return changed;
    }

    public boolean updateSavedDialog(TLRPC.Message message) {
        if (message == null) {
            return false;
        }
        long self = UserConfig.getInstance(currentAccount).getClientUserId();
        long dialogId = MessageObject.getSavedDialogId(self, message);
        for (int i = 0; i < allDialogs.size(); ++i) {
            SavedDialog d = allDialogs.get(i);
            if (d.dialogId == dialogId) {
                d.message = new MessageObject(currentAccount, message, false, false);
                d.top_message_id = d.message.getId();
                return true;
            }
        }
        return false;
    }

    public boolean updatedDialogCount(long dialogId, int messagesCount) {
        return updatedDialogCount(dialogId, messagesCount, false);
    }

    public boolean updatedDialogCount(long dialogId, int messagesCount, boolean forceIfCountNotLoaded) {
        for (int i = 0; i < allDialogs.size(); ++i) {
            SavedDialog d = allDialogs.get(i);
            if (d.dialogId == dialogId) {
                if (d.messagesCount != messagesCount || (!d.messagesCountLoaded && forceIfCountNotLoaded)) {
                    d.messagesCount = messagesCount;
                    d.messagesCountLoaded = true;
                    return true;
                }
                break;
            }
        }
        return false;
    }

    public void update(long dialogId, TLGen_messages_Messages messagesRes) {
        boolean changed = false;
        changed = updateSavedDialogs(messagesRes.messages) || changed;
        if (messagesRes instanceof TLGen_messages_Messages_messagesSlice) {
            changed = updatedDialogCount(dialogId, messagesRes.count) || changed;
        } else if (messagesRes instanceof TLGen_messages_Messages_messages) {
            changed = updatedDialogCount(dialogId, messagesRes.messages.size()) || changed;
        } else if (messagesRes instanceof TLGen_messages_Messages_channelMessages) {
            changed = updatedDialogCount(dialogId, messagesRes.count) || changed;
        }
        if (changed) {
            DialogOwner owner = dialogOwner;
            AndroidUtilities.runOnUIThread(() -> {
                if (owner.current()) update();
            });
        }
    }

    public void updateDeleted(LongSparseArray<ArrayList<Integer>> messageIds) {
        boolean changed = false;
        ArrayList<SavedDialog> updateDialogsLastMessageId = new ArrayList<>();
        for (int i = 0; i < messageIds.size(); ++i) {
            long did = messageIds.keyAt(i);
            ArrayList<Integer> ids = messageIds.valueAt(i);
            int maxId = 0;
            for (int j = 0; j < ids.size(); ++j) {
                maxId = Math.max(maxId, ids.get(j));
            }
            SavedDialog d = null;
            for (int j = 0; j < allDialogs.size(); ++j) {
                if (allDialogs.get(j).dialogId == did) {
                    d = allDialogs.get(j);
                    break;
                }
            }
            if (d != null) {
                if (d.messagesCountLoaded && Math.max(0, d.messagesCount - ids.size()) != d.messagesCount) {
                    d.messagesCount = Math.max(0, d.messagesCount - ids.size());
                    changed = true;
                }
                if (d.messagesCountLoaded && d.messagesCount <= 0) {
                    removeDialog(d.dialogId);
                    changed = true;
                } else if (d.top_message_id <= maxId) {
                    updateDialogsLastMessageId.add(d);
                    changed = true;
                }
            }
        }
        if (changed) {
            if (!updateDialogsLastMessageId.isEmpty()) {
                updateDialogsLastMessage(updateDialogsLastMessageId);
            } else {
                update();
            }
        }
    }

    private void invalidate() {
        if (dialogsLoaded && loadedDialogs.isEmpty()) {
            return;
        }

        // put everything in cached
        for (int i = 0; i < loadedDialogs.size(); ++i) {
            SavedDialog ld = loadedDialogs.get(i);
            SavedDialog cd = null;
            for (int j = 0; j < cachedDialogs.size(); ++j) {
                SavedDialog d = cachedDialogs.get(j);
                if (d.dialogId == ld.dialogId) {
                    cd = d;
                    break;
                }
            }
            if (cd == null && !ld.pinned) {
                cachedDialogs.add(ld);
            }
        }
        // reload
        loadedDialogs.clear();
        dialogsLoaded = false;
        dialogsCount = 0;
        dialogsEndReached = false;
        update();
        loadDialogs(false);
    }

    public void deleteDialog(long did) {
        dialogsCount -= removeDialog(did);
        update();
    }

    public void deleteDialogs(ArrayList<Long> dids) {
        for (int i = 0; i < dids.size(); ++i) {
            dialogsCount -= removeDialog(dids.get(i));
        }
        update();
    }

    public void deleteAllDialogs() {
        dialogsCount = 0;
        allDialogs.clear();
        loadedDialogs.clear();
        cachedDialogs.clear();
        update();
    }

    private int removeDialog(long did) {
        int acount = 0;
        for (int i = 0; i < allDialogs.size(); ++i) {
            if (allDialogs.get(i).dialogId == did) {
                allDialogs.remove(i);
                acount++;
                i--;
            }
        }
        int lcount = 0;
        for (int i = 0; i < loadedDialogs.size(); ++i) {
            if (loadedDialogs.get(i).dialogId == did) {
                loadedDialogs.remove(i);
                lcount++;
                i--;
            }
        }
        for (int i = 0; i < cachedDialogs.size(); ++i) {
            if (cachedDialogs.get(i).dialogId == did) {
                cachedDialogs.remove(i);
                i--;
            }
        }

        return Math.max(acount, lcount);
    }

    public void update() {
        //
        updateAllDialogs(true);
        saveCacheSchedule();
    }

    public boolean updatePinned(ArrayList<Long> dialogIds, boolean pin, boolean toServer) {
        ArrayList<Long> currentOrder = getCurrentPinnedOrder(allDialogs);
        ArrayList<Long> newOrder = new ArrayList<>(currentOrder);
        for (int i = dialogIds.size() - 1; i >= 0; --i) {
            final long did = dialogIds.get(i);
            if (pin && !newOrder.contains(did)) {
                newOrder.add(0, did);
            } else if (!pin) {
                newOrder.remove(did);
            }
        }
        int limit = (
            UserConfig.getInstance(currentAccount).isPremium() ?
                MessagesController.getInstance(currentAccount).config.savedDialogsPinnedLimitPremium.get() :
                MessagesController.getInstance(currentAccount).config.savedDialogsPinnedLimitDefault.get()
        );
        if (newOrder.size() > limit) {
            return false;
        }
        if (!sameOrder(currentOrder, newOrder)) {
            if (toServer) {
                updatePinnedOrderToServer(newOrder);
                return true;
            } else {
                final boolean updateLoaded = updatePinnedOrder(loadedDialogs, newOrder);
                final boolean updateCached = updatePinnedOrder(cachedDialogs, newOrder);
                return updateLoaded || updateCached;
            }
        }
        return false;
    }

    public boolean updatePinnedOrder(ArrayList<Long> newOrder) {
        ArrayList<Long> currentOrder = getCurrentPinnedOrder(allDialogs);
        int limit = (
            UserConfig.getInstance(currentAccount).isPremium() ?
                MessagesController.getInstance(currentAccount).config.savedDialogsPinnedLimitPremium.get() :
                MessagesController.getInstance(currentAccount).config.savedDialogsPinnedLimitDefault.get()
        );
        if (newOrder.size() > limit) {
            return false;
        }
        if (!sameOrder(currentOrder, newOrder)) {
            updatePinnedOrderToServer(newOrder);
        }
        return true;
    }

    private void updatePinnedOrderToServer(ArrayList<Long> newOrder) {
        final boolean updateLoaded = updatePinnedOrder(loadedDialogs, newOrder);
        final boolean updateCached = updatePinnedOrder(cachedDialogs, newOrder);
        if (updateLoaded || updateCached) {
            TLMethod_messages_reorderPinnedSavedDialogs req = new TLMethod_messages_reorderPinnedSavedDialogs();
            req.force = true;
            for (int i = 0; i < newOrder.size(); ++i) {
                final long did = newOrder.get(i);
                TLGen_InputDialogPeer_inputDialogPeer dialogPeer = new TLGen_InputDialogPeer_inputDialogPeer();
                dialogPeer.peer = MessagesController.getInstance(currentAccount).getInputPeer(did);
                if (dialogPeer.peer != null) {
                    req.order.add(dialogPeer);
                }
            }
            ConnectionsManager.getInstance(currentAccount).sendRequest(req, null);
            update();
        }
    }

    public void processUpdate(TLGen_Update update) {
        if (processUpdateInternal(update)) {
            update();
        }
    }

    private boolean processUpdateInternal(TLGen_Update update) {
        if (update instanceof TLGen_Update_updateSavedDialogPinned) {
            TLGen_Update_updateSavedDialogPinned upd = (TLGen_Update_updateSavedDialogPinned) update;
            if (!(upd.peer instanceof TLGen_DialogPeer_dialogPeer)) return false;
            long dialogId = DialogObject.getPeerDialogId(((TLGen_DialogPeer_dialogPeer) upd.peer).peer);
            ArrayList<Long> ids = new ArrayList<>();
            ids.add(dialogId);
            return updatePinned(ids, upd.pinned, false);
        } else if (update instanceof TLGen_Update_updatePinnedSavedDialogs) {
            TLGen_Update_updatePinnedSavedDialogs upd = (TLGen_Update_updatePinnedSavedDialogs) update;
            ArrayList<Long> newOrder = new ArrayList<>(upd.order.size());
            for (int i = 0; i < upd.order.size(); ++i) {
                TLGen_DialogPeer dialogPeer = upd.order.get(i);
                if (!(dialogPeer instanceof TLGen_DialogPeer_dialogPeer)) {
                    continue;
                }
                newOrder.add(DialogObject.getPeerDialogId(((TLGen_DialogPeer_dialogPeer) dialogPeer).peer));
            }
            final boolean updateLoaded = updatePinnedOrder(loadedDialogs, newOrder);
            final boolean updateCached = updatePinnedOrder(cachedDialogs, newOrder);
            return updateLoaded || updateCached;
        }
        return false;
    }

    private ArrayList<Long> getCurrentPinnedOrder(ArrayList<SavedDialog> dialogs) {
        ArrayList<Long> currentOrder = new ArrayList<>();
        for (int i = 0; i < dialogs.size(); ++i) {
            SavedDialog d = dialogs.get(i);
            if (d.pinned) currentOrder.add(d.dialogId);
        }
        return currentOrder;
    }

    private boolean sameOrder(ArrayList<Long> a, ArrayList<Long> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); ++i) {
            if (!Objects.equals(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private boolean updatePinnedOrder(ArrayList<SavedDialog> dialogs, ArrayList<Long> order) {
        ArrayList<Long> currentOrder = getCurrentPinnedOrder(dialogs);
        if (sameOrder(order, currentOrder)) {
            return false;
        }

        // remove all pinned
        ArrayList<SavedDialog> oldPinned = new ArrayList<>();
        for (int i = 0; i < dialogs.size(); ++i) {
            SavedDialog d = dialogs.get(i);
            if (d.pinned) {
                d.pinned = false;
                oldPinned.add(d);
                dialogs.remove(i);
                i--;
            }
        }
        dialogs.addAll(oldPinned);

        // gather new pinned
        ArrayList<SavedDialog> newPinned = new ArrayList<>();
        for (int i = 0; i < dialogs.size(); ++i) {
            SavedDialog d = dialogs.get(i);
            int index;
            if ((index = order.indexOf(d.dialogId)) >= 0) {
                d.pinnedOrder = index;
                d.pinned = true;
                newPinned.add(d);
                dialogs.remove(i);
                i--;
            }
        }

        // sort other not pinned
        Collections.sort(dialogs, (d1, d2) -> d2.getDate() - d1.getDate());

        // sort pinned by new order
        Collections.sort(newPinned, (d1, d2) -> d1.pinnedOrder - d2.pinnedOrder);

        // add pinned
        dialogs.addAll(0, newPinned);

        return true;
    }

    private boolean loadingCache, loadedCache;
    private boolean loadingCacheOnly;
    private void loadCache(Runnable whenDone) {
        if (loadingCache) {
            return;
        }
        loadingCache = true;
        final long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
        final DialogOwner owner = dialogOwner;
        messagesStorage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            SQLiteDatabase db = messagesStorage.getDatabase();
            SQLiteCursor cursor = null;
            SQLiteCursor cursor2 = null;
            final ArrayList<SavedDialog> dialogs = new ArrayList<>();
            final ArrayList<Long> usersToLoad = new ArrayList<>();
            final ArrayList<Long> chatsToLoad = new ArrayList<>();
            final ArrayList<Long> emojiToLoad = new ArrayList<>();

            final ArrayList<TLGen_User> users = new ArrayList<>();
            final ArrayList<TLGen_Chat> chats = new ArrayList<>();
            final ArrayList<TLRPC.Document> emojis = new ArrayList<>();

            try {
                cursor = db.queryFinalized("SELECT did, date, last_mid, pinned, flags, folder_id, last_mid_group, count, unread_count, max_read_id, read_outbox FROM saved_dialogs WHERE forumChatId = ? ORDER BY pinned ASC, date DESC", 0);
                while (cursor.next()) {
                    SavedDialog d = new SavedDialog();
                    d.dialogId = cursor.longValue(0);
                    d.localDate = cursor.intValue(1);
                    d.top_message_id = cursor.intValue(2);
                    d.pinnedOrder = cursor.intValue(3);
                    final int flags = cursor.intValue(4);
                    d.messagesCountLoaded = (flags & 1) != 0;
                    d.pinned = d.pinnedOrder != 999;
                    d.messagesCount = cursor.intValue(7);
                    d.unreadCount = cursor.longValue(8);
                    d.readInboxMaxId = cursor.longValue(9);
                    d.readOutboxMaxId = cursor.longValue(10);
                    if (d.dialogId < 0) {
                        chatsToLoad.add(-d.dialogId);
                    } else {
                        usersToLoad.add(d.dialogId);
                    }

                    cursor2 = db.queryFinalized("SELECT data FROM messages_topics WHERE uid = ? AND mid = ? AND topic_id = ?", selfId, d.top_message_id, d.dialogId);
                    if (cursor2.next()) {
                        NativeByteBuffer buffer = cursor2.byteBufferValue(0);
                        if (buffer != null) {
                            try {
                                TLRPC.Message message = TLRPC.Message.TLdeserialize(buffer, buffer.readInt32(true), true);
                                MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, emojiToLoad);
                                d.message = new MessageObject(currentAccount, message, null, null, null, null, null, false, false, 0, false, false, true);
                            } finally {
                                buffer.reuse();
                            }
                        }
                    }
                    cursor2.dispose();
                    cursor2 = null;

                    dialogs.add(d);
                }

                if (!usersToLoad.isEmpty()) {
                    messagesStorage.getUsersInternal(usersToLoad, users);
                }
                if (!chatsToLoad.isEmpty()) {
                    messagesStorage.getChatsInternal(TextUtils.join(",", chatsToLoad), chats);
                }
                if (!emojiToLoad.isEmpty()) {
                    messagesStorage.getAnimatedEmoji(TextUtils.join(",", emojiToLoad), emojis);
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                    cursor = null;
                }
                if (cursor2 != null) {
                    cursor2.dispose();
                    cursor2 = null;
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!owner.current()) return;
                loadingCache = false;
                loadedCache = true;

                MessagesController.getInstance(currentAccount).putUsers(users, true);
                MessagesController.getInstance(currentAccount).putChats(chats, true);
                AnimatedEmojiDrawable.getDocumentFetcher(currentAccount).processDocuments(emojis);

                cachedDialogs.clear();
                cachedDialogs.addAll(dialogs);
                updateAllDialogs(true);

                if (owner.current() && whenDone != null && !loadingCacheOnly) {
                    whenDone.run();
                }
            });
        });
    }
    private void updateDialogsLastMessage(ArrayList<SavedDialog> dialogs) {
        final long selfId = UserConfig.getInstance(currentAccount).getClientUserId();
        MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
        final DialogOwner owner = dialogOwner;
        messagesStorage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            SQLiteDatabase db = messagesStorage.getDatabase();
            SQLiteCursor cursor = null;

            final ArrayList<Long> dialogsToDelete = new ArrayList<>();
            final LongSparseArray<TLRPC.Message> newMessages = new LongSparseArray<>();

            final ArrayList<Long> usersToLoad = new ArrayList<>();
            final ArrayList<Long> chatsToLoad = new ArrayList<>();
            final ArrayList<Long> emojiToLoad = new ArrayList<>();

            final ArrayList<TLGen_User> users = new ArrayList<>();
            final ArrayList<TLGen_Chat> chats = new ArrayList<>();
            final ArrayList<TLRPC.Document> emojis = new ArrayList<>();

            try {
                for (int i = 0; i < dialogs.size(); ++i) {
                    SavedDialog d = dialogs.get(i);

                    cursor = db.queryFinalized("SELECT mid, data FROM messages_topics WHERE uid = ? AND topic_id = ? ORDER BY mid DESC LIMIT 1", selfId, d.dialogId);
                    if (cursor.next()) {
                        int topMessageId = cursor.intValue(0);
                        NativeByteBuffer buffer = cursor.byteBufferValue(1);
                        if (buffer != null) {
                            try {
                                TLRPC.Message message = TLRPC.Message.TLdeserialize(buffer, buffer.readInt32(true), true);
                                MessagesStorage.addUsersAndChatsFromMessage(message, usersToLoad, chatsToLoad, emojiToLoad);
                                newMessages.put(d.dialogId, message);
                            } finally {
                                buffer.reuse();
                            }
                        }
                    } else {
                        dialogsToDelete.add(d.dialogId);
                    }
                    cursor.dispose();
                    cursor = null;
                }

                if (!usersToLoad.isEmpty()) {
                    messagesStorage.getUsersInternal(usersToLoad, users);
                }
                if (!chatsToLoad.isEmpty()) {
                    messagesStorage.getChatsInternal(TextUtils.join(",", chatsToLoad), chats);
                }
                if (!emojiToLoad.isEmpty()) {
                    messagesStorage.getAnimatedEmoji(TextUtils.join(",", emojiToLoad), emojis);
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                    cursor = null;
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!owner.current()) return;
                MessagesController.getInstance(currentAccount).putUsers(users, true);
                MessagesController.getInstance(currentAccount).putChats(chats, true);
                AnimatedEmojiDrawable.getDocumentFetcher(currentAccount).processDocuments(emojis);

                for (int i = 0; i < dialogsToDelete.size(); ++i) {
                    removeDialog(dialogsToDelete.get(i));
                }
                for (int i = 0; i < newMessages.size(); ++i) {
                    long did = newMessages.keyAt(i);
                    TLRPC.Message message = newMessages.valueAt(i);
                    MessageObject messageObject = new MessageObject(currentAccount, message, null, null, null, null, null, false, false, 0, false, false, true);
                    for (int j = 0; j < loadedDialogs.size(); ++j) {
                        SavedDialog d = loadedDialogs.get(j);
                        if (d.dialogId == did) {
                            d.top_message_id = messageObject.getId();
                            d.message = messageObject;
                        }
                    }
                    for (int j = 0; j < cachedDialogs.size(); ++j) {
                        SavedDialog d = cachedDialogs.get(j);
                        if (d.dialogId == did) {
                            d.top_message_id = messageObject.getId();
                            d.message = messageObject;
                        }
                    }
                }

                update();
            });
        });
    }

    private final Runnable saveCacheRunnable = this::saveCache;
    private void saveCacheSchedule() {
        if (!dialogOwner.current()) return;
        AndroidUtilities.cancelRunOnUIThread(saveCacheRunnable);
        AndroidUtilities.runOnUIThread(saveCacheRunnable, 450);
    }

    private boolean saving;
    private void saveCache() {
        if (!dialogOwner.current() || dialogOwner.user == 0 || saving) {
            return;
        }
        saving = true;
        ArrayList<SavedDialog> dialogsToSave = new ArrayList(allDialogs);
        MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
        final DialogOwner owner = dialogOwner;
        messagesStorage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            SQLiteDatabase db = messagesStorage.getDatabase();
            SQLitePreparedStatement state = null;
            try {
                SQLitePreparedStatement state2 = db.executeFast("DELETE FROM saved_dialogs WHERE forumChatId = ?");
                state2.requery();
                state2.bindLong(1, 0);
                state2.step();
                state2.dispose();

                state = db.executeFast("REPLACE INTO saved_dialogs VALUES(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
                for (int i = 0; i < dialogsToSave.size(); ++i) {
                    SavedDialog d = dialogsToSave.get(i);
                    state.requery();
                    state.bindLong(1, d.dialogId);
                    state.bindInteger(2, d.getDate());
                    state.bindInteger(3, d.top_message_id);
                    state.bindInteger(4, d.pinned ? i : 999);
                    state.bindInteger(5, d.messagesCountLoaded ? 1 : 0);
                    state.bindInteger(6, 0);
                    state.bindInteger(7, 0);
                    state.bindInteger(8, d.messagesCount);
                    state.bindLong(9, 0);
                    state.bindLong(10, d.unreadCount);
                    state.bindLong(11, d.readInboxMaxId);
                    state.bindLong(12, d.readOutboxMaxId);

                    state.step();
                }
                state.dispose();

            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (state != null) {
                    state.dispose();
                    state = null;
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!owner.current()) return;
                saving = false;
            });
        });
    }
    private void deleteCache() {
        if (saving) {
            return;
        }
        saving = true;
        MessagesStorage messagesStorage = MessagesStorage.getInstance(currentAccount);
        final DialogOwner owner = dialogOwner;
        messagesStorage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            SQLiteDatabase db = messagesStorage.getDatabase();
            try {
                SQLitePreparedStatement state2 = db.executeFast("DELETE FROM saved_dialogs WHERE forumChatId = ?");
                state2.requery();
                state2.bindLong(1, 0);
                state2.step();
                state2.dispose();
            } catch (Exception e) {
                FileLog.e(e);
            }
            AndroidUtilities.runOnUIThread(() -> {
                if (!owner.current()) return;
                saving = false;
                loadedCache = false;
            });
        });
    }

    public static class SavedDialog {
        public long dialogId;
        public boolean pinned;
        public int top_message_id;
        public MessageObject message;
        public int messagesCount;
        public long unreadCount;
        public long readInboxMaxId;
        public long readOutboxMaxId;

        public boolean messagesCountLoaded;

        // used only in cache
        private int localDate;

        // used only when sorting in update
        private int pinnedOrder;

        private int lastDate;

        public int getDate() {
            lastDate = getDateInternal();
            return lastDate;
        }

        private int getDateInternal() {
            if (message == null || message.messageOwner == null) {
                return localDate;
            }
            if ((message.messageOwner.flags & TLRPC.MESSAGE_FLAG_EDITED) != 0) {
                return message.messageOwner.edit_date;
            }
            return message.messageOwner.date;
        }

        public boolean isHidden() {
            return message != null && message.messageOwner != null && message.messageOwner.action instanceof TLGen_MessageAction_messageActionHistoryClear;
        }

        public static SavedDialog fromMessage(int currentAccount, TLRPC.Message message, boolean isSavedMessage) {
            SavedDialog d = new SavedDialog();
            d.dialogId = MessageObject.getSavedDialogId(UserConfig.getInstance(currentAccount).getClientUserId(), message);
            d.pinned = false;
            d.top_message_id = message.id;
            d.message = new MessageObject(currentAccount, message, null, null, null, null, null, false, false, 0, false, false, isSavedMessage);
            return d;
        }

        public static SavedDialog fromTL(int currentAccount, TLGen_SavedDialog tl, ArrayList<TLRPC.Message> messages, boolean isSavedMessage) {
            SavedDialog d = new SavedDialog();
            d.dialogId = DialogObject.getPeerDialogId(tl.peer);
            d.pinned = tl.pinned;
            d.top_message_id = tl.top_message;
            d.unreadCount = tl.unread_count;
            d.readInboxMaxId = tl.read_inbox_max_id;
            d.readOutboxMaxId = tl.read_outbox_max_id;
            TLRPC.Message message = null;
            for (int i = 0; i < messages.size(); ++i) {
                TLRPC.Message msg = messages.get(i);
                if (d.top_message_id == msg.id) {
                    message = msg;
                    break;
                }
            }
            if (message != null) {
                d.message = new MessageObject(currentAccount, message, null, null, null, null, null, false, false, 0, false, false, isSavedMessage);
            }
            return d;
        }
    }
    public static void openSavedMessages() {
        BaseFragment lastFragment = LaunchActivity.getLastFragment();
        if (lastFragment == null) {
            return;
        }
        Bundle args = new Bundle();
        args.putLong("user_id", UserConfig.getInstance(lastFragment.getCurrentAccount()).getClientUserId());
        lastFragment.presentFragment(new ChatActivity(args));
    }

    public static void openSavedMessagesReminders() {
        BaseFragment lastFragment = LaunchActivity.getLastFragment();
        if (lastFragment == null) {
            return;
        }
        Bundle args = new Bundle();
        args.putLong("user_id", UserConfig.getInstance(lastFragment.getCurrentAccount()).getClientUserId());
        args.putInt("chatMode", ChatActivity.MODE_SCHEDULED);
        lastFragment.presentFragment(new ChatActivity(args));
    }

    public void checkSavedDialogCount(long dialogId) {
        SavedDialog d = findSavedDialog(dialogId);
        if (d != null && !d.messagesCountLoaded) {
            hasSavedMessages(dialogId, null);
        }
    }

    private final LongSparseArray<SavedHistoryCheck> checkMessagesCallbacks = new LongSparseArray<>();

    private final class SavedHistoryCheck implements ConnectionsManager.RequestDelegateWithCancellation {
        final long did;
        final DialogOwner owner = dialogOwner;
        final ArrayList<Utilities.Callback<Boolean>> callbacks = new ArrayList<>();
        boolean refreshCount;
        int requestId;

        SavedHistoryCheck(long did) {
            this.did = did;
        }

        boolean currentOwner() {
            return owner.user != 0 && owner.current();
        }

        void subscribe(Utilities.Callback<Boolean> callback) {
            if (callback == null) refreshCount = true;
            else callbacks.add(callback);
        }

        void cancel() {
            if (checkMessagesCallbacks.get(did) != this) return;
            checkMessagesCallbacks.remove(did);
            callbacks.clear();
            if (requestId > 0 && currentOwner()) {
                ConnectionsManager.getInstance(currentAccount).cancelRequest(requestId, false);
            }
        }

        @Override
        public void onCancelled() {
            AndroidUtilities.runOnUIThread(() -> complete(null));
        }

        @Override
        public void run(TLObject response, TLRPC.TL_error error) {
            AndroidUtilities.runOnUIThread(() -> complete(response));
        }

        private void complete(TLObject response) {
            if (checkMessagesCallbacks.get(did) != this) return;
            checkMessagesCallbacks.remove(did);
            try {
                if (!currentOwner() || !(response instanceof TLGen_messages_Messages r)) return;
                int count = r.messages.size();
                if (r instanceof TLGen_messages_Messages_messagesSlice) {
                    count = ((TLGen_messages_Messages_messagesSlice) r).count;
                }

                MessagesController.getInstance(currentAccount).putUsers(r.users, false);
                MessagesController.getInstance(currentAccount).putChats(r.chats, false);
                MessagesStorage.getInstance(currentAccount).putUsersAndChats(r.users, r.chats, true, true);

                if (count > 0) {
                    if (!updatedDialogCount(did, count, true)) {
                        if (!r.messages.isEmpty()) {
                            SavedDialog dialog = SavedDialog.fromMessage(currentAccount, r.messages.get(0), true);
                            dialog.messagesCount = count;
                            dialog.messagesCountLoaded = true;
                            cachedDialogs.add(dialog);
                            update();
                        }
                    } else {
                        update();
                    }
                }

                for (Utilities.Callback<Boolean> callback : callbacks) {
                    callback.run(count > 0);
                }
            } finally {
                callbacks.clear();
            }
        }
    }

    public void removeSavedMessagesCallback(long did, Utilities.Callback<Boolean> callback) {
        SavedHistoryCheck check = checkMessagesCallbacks.get(did);
        if (check != null && check.callbacks.remove(callback) && check.callbacks.isEmpty() && !check.refreshCount) {
            check.cancel();
        }
    }

    public void hasSavedMessages(long did, Utilities.Callback<Boolean> whenDone) {
        final SavedDialog savedDialog = findSavedDialog(did);
        if (dialogOwner.user == 0) return;
        if (savedDialog != null && savedDialog.messagesCount > 0 && savedDialog.messagesCountLoaded) {
            if (whenDone != null) whenDone.run(true);
            return;
        }

        SavedHistoryCheck previous = checkMessagesCallbacks.get(did);
        if (previous != null) {
            if (previous.currentOwner()) {
                previous.subscribe(whenDone);
                return;
            }
            previous.cancel();
        }
        SavedHistoryCheck check = new SavedHistoryCheck(did);
        check.subscribe(whenDone);
        checkMessagesCallbacks.put(did, check);

        TLMethod_messages_getSavedHistory req = new TLMethod_messages_getSavedHistory();
        req.peer = MessagesController.getInstance(currentAccount).getInputPeer(did);
        req.limit = 1;
        req.hash = 0;
        req.offset_id = Integer.MAX_VALUE;
        req.offset_date = Integer.MAX_VALUE;
        req.add_offset = -1;
        check.requestId = ConnectionsManager.getInstance(currentAccount).sendRequest(req, check);
    }
}
