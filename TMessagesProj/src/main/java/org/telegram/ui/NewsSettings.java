/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.ui;

import android.content.SharedPreferences;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class NewsSettings {

    public static final int CARD_NONE = 0, CARD_ARCHIVE = 1, CARD_FOLDERS = 2;

    private static final String CACHE_KEY = "news_settings_cache";
    private static final String INTERESTS_KEY = "news_interests_cache";
    private static final String HIDDEN_KEY = "news_hidden";
    private static final NewsSettings[] instances = new NewsSettings[UserConfig.MAX_ACCOUNT_COUNT];

    public record Owner(int slot, long user, int login, long session) {
        public static Owner capture(int account) {
            UserConfig config = UserConfig.getInstance(account);
            return new Owner(account, config.getClientUserId(), config.loginTime, InAppNotifications.session(account));
        }

        public boolean current(int account) {
            return account == slot && InAppNotifications.isCurrent(account, user, session)
                    && UserConfig.getInstance(account).loginTime == login;
        }

        String key(String name) {
            return name + "_" + user + "_" + login;
        }
    }

    private final Owner owner;

    private NewsSettings(int account) {
        owner = Owner.capture(account);
        if (owner.current(account)) {
            read(account);
            confirmedArchive = includeArchive;
            confirmedFolders.addAll(folders);
            readHidden(account);
        }
    }

    private static NewsSettings get(int account) {
        NewsSettings settings = instances[account];
        if (settings == null || !settings.owner.current(account)) {
            instances[account] = settings = new NewsSettings(account);
        }
        return settings;
    }

    private long sourceVersion, translationVersion, tabVersion;
    private boolean sourcePending, translationPending, tabPending;
    private long confirmedSourceVersion, confirmedTranslationVersion, confirmedInterestsVersion;
    private boolean translationKnown, skippedEdited;
    private boolean archiveEdited, foldersEdited, archiveKnown;
    private boolean confirmedArchive = true;
    private final HashSet<Integer> confirmedFolders = new HashSet<>();
    private long loadSerial;
    private boolean loadingSettings;
    private Set<Integer> partialFolderScope;
    private record SourceEdit(Boolean archive, ArrayList<Integer> folders, Set<Integer> partialScope, Utilities.Callback<Boolean> done) {}
    private SourceEdit queuedSources;
    private boolean savingFolders;
    private long interestsReadSerial, acceptedInterestsRead;
    private long interestsVersion;
    private boolean interestsPending;

    private static final long CURRENT = -1;
    private static final long SKIP = -2;

    record Snapshot(Owner owner, long sources, long translation, long tab) {}

    static Snapshot snapshot(int account) {
        NewsSettings s = get(account);
        return new Snapshot(s.owner, s.sourceVersion, s.translationVersion, s.tabVersion);
    }

    private boolean includeArchive = true;
    private final HashSet<Integer> folders = new HashSet<>();
    private boolean openAdded;
    private record Translation(boolean enabled, String target, HashSet<String> skipped) {}
    private Translation previousTranslation;

    private void editTranslation() {
        if (!translationPending) previousTranslation = new Translation(translateEnabled, translateTarget, skipped);
        translationVersion++;
        translationPending = true;
    }

    private boolean translateEnabled;
    private String translateTarget;
    private HashSet<String> skipped;
    private final ArrayList<Long> hidden = new ArrayList<>();
    private static final class HiddenChange {
        int latest, waiting, accepted;
        boolean counted, hiding;
    }
    private final android.util.LongSparseArray<HiddenChange> pendingHidden = new android.util.LongSparseArray<>();
    private long hiddenVersion;
    private int hiddenTotal = -1;
    private final java.util.LinkedHashSet<Long> confirmedHidden = new java.util.LinkedHashSet<>();
    static final Object HIDDEN_CHANGED = new Object();
    static final Object INTERESTS_CHANGED = new Object();

    private void readHidden(int account) {
        String value = MessagesController.getMainSettings(account).getString(owner.key(HIDDEN_KEY), "");
        if (value.isEmpty()) return;
        for (String id : value.split(",")) {
            try {
                long channel = Long.parseLong(id);
                if (channel > 0) confirmedHidden.add(channel);
            } catch (NumberFormatException ignored) {}
        }
        hidden.addAll(confirmedHidden);
    }

    private void saveHidden(int account) {
        java.util.LinkedHashSet<Long> ordered = new java.util.LinkedHashSet<>();
        for (Long id : hidden) if (confirmedHidden.contains(id)) ordered.add(id);
        ordered.addAll(confirmedHidden);
        confirmedHidden.clear();
        confirmedHidden.addAll(ordered);
        MessagesController.getMainSettings(account).edit()
                .putString(owner.key(HIDDEN_KEY), TextUtils.join(",", ordered)).apply();
    }

    private void hiddenChanged(int account) {
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated, HIDDEN_CHANGED);
    }

    static int hiddenTotal(int account) {
        return get(account).hiddenTotal;
    }

    static void acceptHiddenTotal(int account, int count) {
        NewsSettings s = get(account);
        if (count < 0 || count == s.hiddenTotal) return;
        if (s.pendingHidden.size() != 0 && (count != 0 || s.hiddenTotal >= 0)) return;
        s.hiddenTotal = count;
        s.hiddenChanged(account);
    }

    static boolean isHidden(int account, long id) {
        NewsSettings s = get(account);
        HiddenChange change = s.pendingHidden.get(id);
        return s.confirmedHidden.contains(id) || change != null && change.hiding;
    }


    static long hiddenVersion(int account) {
        return get(account).hiddenVersion;
    }


    private void read(int account) {
        String value = MessagesController.getMainSettings(account).getString(owner.key(CACHE_KEY), null);
        if (value == null) return;
        try {
            SerializedData data = new SerializedData(Base64.decode(value, Base64.DEFAULT));
            includeArchive = data.readBool(false);
            for (int i = 0, n = data.readInt32(false); i < n; i++) folders.add(data.readInt32(false));
            openAdded = data.readBool(false);
            translateEnabled = data.readBool(false);
            String to = data.readString(false);
            translateTarget = to.isEmpty() ? null : to;
            if (data.readBool(false)) {
                skipped = new HashSet<>();
                for (int i = 0, n = data.readInt32(false); i < n; i++) skipped.add(data.readString(false));
            }
            data.cleanup();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void write(int account) {
        SerializedData data = new SerializedData();
        data.writeBool(confirmedArchive);
        data.writeInt32(confirmedFolders.size());
        for (int id : confirmedFolders) data.writeInt32(id);
        data.writeBool(openAdded);
        Translation saved = previousTranslation;
        String target = saved == null ? translateTarget : saved.target;
        HashSet<String> excluded = saved == null ? skipped : saved.skipped;
        data.writeBool(saved == null ? translateEnabled : saved.enabled);
        data.writeString(target == null ? "" : target);
        data.writeBool(excluded != null);
        if (excluded != null) {
            data.writeInt32(excluded.size());
            for (String code : excluded) data.writeString(code);
        }
        MessagesController.getMainSettings(account).edit().putString(owner.key(CACHE_KEY), Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).apply();
        data.cleanup();
    }

    public static void apply(int account, TLGen_FeedSettings settings) {
        apply(account, settings, new Snapshot(Owner.capture(account), CURRENT, CURRENT, CURRENT));
    }

    static void apply(int account, TLGen_FeedSettings settings, Snapshot request) {
        if (settings == null || !request.owner.current(account)) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> apply(account, settings, request));
            return;
        }
        NewsSettings s = get(account);
        boolean changed = false;
        if (!s.sourcePending && (request.sources == CURRENT || request.sources == s.sourceVersion)) {
            if (settings.exclude_archive) NewsHints.setArchiveAnswered(account);
            if (!settings.filter_ids.isEmpty()) NewsHints.setFoldersAnswered(account);
            boolean include = !settings.exclude_archive;
            HashSet<Integer> filter = new HashSet<>(settings.filter_ids);
            s.confirmedSourceVersion = s.sourceVersion;
            s.archiveKnown = true;
            if (include != s.confirmedArchive || !filter.equals(s.confirmedFolders)) {
                s.confirmedArchive = include;
                s.confirmedFolders.clear();
                s.confirmedFolders.addAll(filter);
                s.sourceVersion++;
                changed = true;
            }
            changed |= s.restoreSources();
        }
        if (!s.tabPending && (request.tab == CURRENT || request.tab == s.tabVersion)
                && settings.open_added != s.openAdded) {
            s.openAdded = settings.open_added;
            s.tabVersion++;
            changed = true;
        }
        if (!s.translationPending && (request.translation == CURRENT || request.translation == s.translationVersion)) {
            s.confirmedTranslationVersion = s.translationVersion;
            s.translationKnown = true;
            String to = settings.for_you_translate_to_lang;
            boolean enabled = !TextUtils.isEmpty(to);
            if (enabled) NewsHints.setTranslateAnswered(account);
            HashSet<String> skip = settings.for_you_do_not_translate_langs == null
                    ? null : new HashSet<>(settings.for_you_do_not_translate_langs);
            if (enabled != s.translateEnabled || enabled && !to.equals(s.translateTarget)
                    || !java.util.Objects.equals(skip, s.skipped)) {
                s.translateEnabled = enabled;
                if (enabled) s.translateTarget = to;
                s.skipped = skip;
                s.translationVersion++;
                changed = true;
            }
        } else if (s.translationPending && !s.translationKnown && request.translation != SKIP
                && s.previousTranslation != null) {
            s.translationKnown = true;
            s.previousTranslation = translationOf(settings, s.previousTranslation.target);
            if (!s.skippedEdited) {
                s.skipped = s.previousTranslation.skipped;
                if (s.translateEnabled && s.skipped == null) s.skipped = defaultSkippedLanguages(account);
            }
            changed = true;
        }
        if (changed) {
            s.write(account);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated);
        }
    }

    public static TLGen_FeedSettings settingsOf(TLGen_feed_FeedMessages response) {
        if (response instanceof TLGen_feed_FeedMessages_feedMessages) return ((TLGen_feed_FeedMessages_feedMessages) response).settings;
        if (response instanceof TLGen_feed_FeedMessages_feedMessagesNotModified) return ((TLGen_feed_FeedMessages_feedMessagesNotModified) response).settings;
        return null;
    }


    public static void load(int account) {
        NewsSettings s = get(account);
        Snapshot requestOwner = snapshot(account);
        long serial = ++s.loadSerial;
        s.loadingSettings = true;
        ConnectionsManager.getInstance(account).sendRequest(new TLMethod_feed_getSettings(), withCancellation((response, error) ->
                AndroidUtilities.runOnUIThread(() -> {
                    if (!requestOwner.owner.current(account) || serial != s.loadSerial) return;
                    s.loadingSettings = false;
                    if (error == null && response instanceof TLGen_FeedSettings settings) {
                        apply(account, settings, requestOwner);
                    } else if (!s.sourcePending && s.sourceVersion == requestOwner.sources) {
                        s.archiveKnown = false;
                    }
                    s.flushSources(account);
                })));
    }

    static ConnectionsManager.RequestDelegateWithCancellation withCancellation(org.telegram.tgnet.RequestDelegate delegate) {
        return new ConnectionsManager.RequestDelegateWithCancellation() {
            @Override public void run(org.telegram.tgnet.TLObject response, TLRPC.TL_error error) {
                delegate.run(response, error);
            }
            @Override public void onCancelled() { delegate.run(null, null); }
        };
    }

    private boolean syncUnseenFolders(Set<Integer> scope, java.util.Collection<Integer> output) {
        if (scope == null || output == null) return false;
        boolean changed = output.removeIf(id -> !scope.contains(id) && !confirmedFolders.contains(id));
        for (int id : confirmedFolders) {
            if (!scope.contains(id) && !output.contains(id)) changed |= output.add(id);
        }
        return changed;
    }

    private boolean restoreSources() {
        if (queuedSources != null) syncUnseenFolders(queuedSources.partialScope, queuedSources.folders);
        Set<Integer> scope = foldersEdited ? partialFolderScope : queuedSources != null ? queuedSources.partialScope : null;
        boolean changed = syncUnseenFolders(scope, folders);
        if (!archiveEdited && (queuedSources == null || queuedSources.archive == null) && includeArchive != confirmedArchive) {
            includeArchive = confirmedArchive;
            changed = true;
        }
        if (!foldersEdited && (queuedSources == null || queuedSources.folders == null) && !folders.equals(confirmedFolders)) {
            folders.clear();
            folders.addAll(confirmedFolders);
            changed = true;
        }
        return changed;
    }

    public static void saveSources(int account, Utilities.Callback<Boolean> done) {
        NewsSettings s = get(account);
        SourceEdit previous = s.queuedSources;
        Boolean archive = previous == null ? null : previous.archive;
        if (s.archiveEdited) archive = s.includeArchive;
        ArrayList<Integer> folders = previous == null ? null : previous.folders;
        if (s.foldersEdited) folders = new ArrayList<>(s.folders);
        Set<Integer> partialScope = s.foldersEdited ? s.partialFolderScope : previous != null ? previous.partialScope : null;
        s.queuedSources = new SourceEdit(archive, folders, partialScope, done);
        s.partialFolderScope = null;
        s.archiveEdited = s.foldersEdited = false;
        if (previous != null && previous.done != null) previous.done.run(false);
        s.flushSources(account);
    }

    static boolean sourceFoldersReady(int account) {
        return MessagesController.getInstance(account).dialogFiltersLoaded && UserConfig.getInstance(account).filtersLoaded;
    }

    static boolean checkFolderEdits(int account) {
        NewsSettings s = get(account);
        SourceEdit pending = s.queuedSources;
        if (!s.foldersEdited && (pending == null || pending.folders == null)) return false;
        if (!sourceFoldersReady(account)) return false;
        ArrayList<MessagesController.DialogFilter> filters = MessagesController.getInstance(account).getDialogFilters();
        if (filters == null) return false;
        HashSet<Integer> available = new HashSet<>();
        for (MessagesController.DialogFilter filter : filters) {
            if (isSourceFolder(filter)) available.add(filter.id);
        }
        if (pending != null && pending.folders != null && pending.folders.retainAll(available) && pending.folders.isEmpty()) {
            s.queuedSources = new SourceEdit(pending.archive, null, null, pending.done);
        }
        if (!s.folders.retainAll(available)) return false;
        if (s.folders.isEmpty()) {
            s.foldersEdited = false;
            s.partialFolderScope = null;
            if (s.queuedSources != null && s.queuedSources.folders != null) s.folders.addAll(s.queuedSources.folders);
            else s.folders.addAll(s.confirmedFolders);
        }
        return true;
    }

    private void flushSources(int account) {
        if (queuedSources != null && owner.current(account) && checkFolderEdits(account)) notifySettings(account);
        SourceEdit edit = queuedSources;
        if (edit == null || !owner.current(account)) return;
        if (sourcePending && (savingFolders || edit.archive == null)) return;
        if (loadingSettings && (edit.archive == null || edit.partialScope != null)) return;
        queuedSources = null;
        if (edit.archive == null && (edit.folders == null || !archiveKnown)) {
            if (restoreSources()) notifySettings(account);
            if (edit.done != null) edit.done.run(false);
            return;
        }
        TLMethod_feed_getFeed req = new TLMethod_feed_getFeed();
        req.limit = 1;
        req.settings = new TLGen_FeedSourcesSettings();
        req.settings.exclude_archive = !(edit.archive != null ? edit.archive : confirmedArchive);
        boolean archiveOnly = edit.partialScope != null && !archiveKnown;
        req.settings.filter_ids = archiveOnly ? null : edit.folders;
        sourcePending = true;
        savingFolders = req.settings.filter_ids != null;
        long version = ++sourceVersion;
        ConnectionsManager.getInstance(account).sendRequest(req, withCancellation((response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!owner.current(account)) return;
            TLGen_FeedSettings settings = error == null && response instanceof TLGen_feed_FeedMessages messages ? settingsOf(messages) : null;
            if (version != sourceVersion) {
                if (settings != null && version > confirmedSourceVersion) {
                    confirmedSourceVersion = version;
                    confirmedArchive = !settings.exclude_archive;
                    archiveKnown = true;
                    confirmedFolders.clear();
                    confirmedFolders.addAll(settings.filter_ids);
                    write(account);
                    if (!sourcePending) {
                        sourceVersion++;
                        if (restoreSources()) notifySettings(account);
                    }
                }
                if (edit.done != null) edit.done.run(false);
                return;
            }
            sourcePending = false;
            sourceVersion++;
            if (settings != null) {
                apply(account, settings, new Snapshot(owner, sourceVersion, SKIP, SKIP));
            } else if (restoreSources()) {
                notifySettings(account);
            }
            boolean accepted = !archiveOnly && settings != null && settings.exclude_archive == req.settings.exclude_archive
                    && (edit.folders == null || confirmedFolders.equals(new HashSet<>(edit.folders)));
            if (edit.done != null) edit.done.run(accepted && queuedSources == null && !archiveEdited && !foldersEdited);
            flushSources(account);
        })));
    }

    private static void notifySettings(int account) {
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated);
    }

    private static Translation translationOf(TLGen_FeedSettings settings, String fallback) {
        String target = settings.for_you_translate_to_lang;
        boolean enabled = !TextUtils.isEmpty(target);
        return new Translation(enabled, enabled ? target : fallback, settings.for_you_do_not_translate_langs == null
                ? null : new HashSet<>(settings.for_you_do_not_translate_langs));
    }

    static void cancelForYouEdit(int account) {
        get(account).finishTranslationEdit(account, null);
    }

    private void finishTranslationEdit(int account, TLGen_FeedSettings reply) {
        Translation previous = previousTranslation;
        previousTranslation = null;
        translationPending = false;
        translationVersion++;
        skippedEdited = false;
        if (reply != null) {
            apply(account, reply, new Snapshot(owner, SKIP, translationVersion, SKIP));
            write(account);
        } else if (previous != null) {
            translateEnabled = previous.enabled;
            translateTarget = previous.target;
            skipped = previous.skipped;
            notifySettings(account);
        }
    }

    public static void saveForYou(int account, Utilities.Callback<Boolean> done) {
        NewsSettings s = get(account);
        TLMethod_feed_setForYouSettings req = new TLMethod_feed_setForYouSettings();
        if (s.translateEnabled) req.translate_to_lang = NewsTranslator.target(account);
        if (s.skipped != null && (s.skippedEdited || s.translationKnown)) {
            req.do_not_translate_langs = new ArrayList<>(s.skipped);
        }
        long version = ++s.translationVersion;
        s.translationPending = true;
        ConnectionsManager.getInstance(account).sendRequest(req, withCancellation((response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!s.owner.current(account)) return;
            boolean current = version == s.translationVersion;
            TLGen_FeedSettings reply = error == null && response instanceof TLGen_FeedSettings settings ? settings : null;
            boolean ok = current && reply != null
                    && (req.translate_to_lang == null ? TextUtils.isEmpty(reply.for_you_translate_to_lang)
                            : req.translate_to_lang.equals(reply.for_you_translate_to_lang))
                    && (req.do_not_translate_langs == null || new HashSet<>(req.do_not_translate_langs).equals(
                            reply.for_you_do_not_translate_langs == null ? java.util.Collections.emptySet()
                                    : new HashSet<>(reply.for_you_do_not_translate_langs)));
            if (current) {
                s.finishTranslationEdit(account, reply);
            } else if (reply != null && version > s.confirmedTranslationVersion) {
                if (s.translationPending) {
                    s.confirmedTranslationVersion = version;
                    s.translationKnown = true;
                    s.previousTranslation = translationOf(reply, s.previousTranslation == null ? null : s.previousTranslation.target);
                    s.write(account);
                } else {
                    Translation confirmed = translationOf(reply, s.translateTarget);
                    s.confirmedTranslationVersion = version;
                    s.translationKnown = true;
                    s.translationVersion++;
                    s.translateEnabled = confirmed.enabled;
                    s.translateTarget = confirmed.target;
                    s.skipped = confirmed.skipped;
                    s.write(account);
                    notifySettings(account);
                }
            }
            if (done != null) done.run(ok);
        })));
    }

    public static void setSelectedTab(int account, boolean added) {
        NewsSettings s = get(account);
        if (s.openAdded == added) return;
        s.openAdded = added;
        s.write(account);
        TLMethod_feed_setSelectedTab req = new TLMethod_feed_setSelectedTab();
        req.open_added = added;
        long version = ++s.tabVersion;
        s.tabPending = true;
        ConnectionsManager.getInstance(account).sendRequest(req, withCancellation((response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!s.owner.current(account) || version != s.tabVersion) return;
            s.tabPending = false;
            s.tabVersion++;
            if (response instanceof TLGen_FeedSettings settings) {
                apply(account, settings, new Snapshot(s.owner, SKIP, SKIP, s.tabVersion));
            }
        })));
    }

    public static void setChannelHidden(int account, long chatId, boolean hide, Utilities.Callback<TLRPC.TL_error> done) {
        NewsSettings s = get(account);
        if (!s.owner.current(account)) return;
        int previous = s.hidden.indexOf(chatId);
        HiddenChange pending = s.pendingHidden.get(chatId);
        if (pending == null) {
            pending = new HiddenChange();
            pending.counted = !hide || s.confirmedHidden.contains(chatId);
            s.pendingHidden.put(chatId, pending);
        }
        HiddenChange change = pending;
        int operation = ++change.latest;
        change.waiting++;
        change.hiding |= hide;
        s.hiddenVersion++;
        if (hide) addHiddenChannel(account, chatId);
        else removeHiddenChannel(account, chatId);
        if (hide) s.hiddenChanged(account);
        Utilities.Callback<TLRPC.TL_error> complete = error -> {
            if (!s.owner.current(account) || s.pendingHidden.get(chatId) != change) return;
            change.waiting--;
            s.hiddenVersion++;
            if (error == null && operation > change.accepted) {
                change.accepted = operation;
                if (hide) s.confirmedHidden.add(chatId);
                else s.confirmedHidden.remove(chatId);
                if (s.hiddenTotal >= 0 && hide != change.counted) {
                    s.hiddenTotal = Math.max(0, s.hiddenTotal + (hide ? 1 : -1));
                }
                change.counted = hide;
                s.saveHidden(account);
            }
            boolean latest = operation == change.latest;
            boolean committed = latest && error == null;
            if (committed || change.waiting == 0) {
                s.pendingHidden.remove(chatId);
                if (committed) {
                    NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated,
                            HIDDEN_CHANGED, chatId, hide);
                } else {
                    s.hidden.remove(chatId);
                    if (s.pendingHidden.size() == 0) {
                        s.hidden.clear();
                        s.hidden.addAll(s.confirmedHidden);
                    } else if (s.confirmedHidden.contains(chatId)) {
                        s.hidden.add(Math.min(Math.max(0, previous), s.hidden.size()), chatId);
                    }
                    s.hiddenChanged(account);
                }
            }
            if (latest && done != null) done.run(error);
        };
        MessagesController controller = MessagesController.getInstance(account);
        if (controller.getChat(chatId) != null) {
            sendHiddenChange(account, chatId, hide, complete);
            return;
        }
        org.telegram.messenger.MessagesStorage storage = org.telegram.messenger.MessagesStorage.getInstance(account);
        if (!storage.getStorageQueue().postRunnable(() -> {
            if (!s.owner.current(account)) return;
            TLGen_Chat cached = storage.getChat(chatId);
            AndroidUtilities.runOnUIThread(() -> {
                if (!s.owner.current(account) || s.pendingHidden.get(chatId) != change) return;
                if (change.latest != operation) {
                    complete.run(hiddenError());
                    return;
                }
                if (cached != null && controller.getChat(chatId) == null) controller.putChat(cached, true);
                sendHiddenChange(account, chatId, hide, complete);
            });
        })) AndroidUtilities.runOnUIThread(() -> complete.run(hiddenError()));
    }

    private static TLRPC.TL_error hiddenError() {
        TLRPC.TL_error error = new TLRPC.TL_error();
        error.code = 400;
        error.text = "CHANNEL_INVALID";
        return error;
    }

    private static void sendHiddenChange(int account, long chatId, boolean hide, Utilities.Callback<TLRPC.TL_error> complete) {
        MessagesController controller = MessagesController.getInstance(account);
        TLGen_Chat chat = controller.getChat(chatId);
        TLGen_InputChannel channel;
        if (ChatObject.isChannel(chat) && chat.access_hash == 0 && chat.fromMessageDialogId != 0 && chat.fromMessageId != 0) {
            TLGen_InputChannel_inputChannelFromMessage ref = new TLGen_InputChannel_inputChannelFromMessage();
            ref.channel_id = chat.id;
            ref.msg_id = chat.fromMessageId;
            ref.peer = controller.getInputPeer(chat.fromMessageDialogId);
            channel = ref.peer == null ? null : ref;
        } else {
            channel = MessagesController.getInputChannel(chat);
        }
        if (channel == null || channel instanceof TLGen_InputChannel_inputChannelEmpty) {
            AndroidUtilities.runOnUIThread(() -> complete.run(hiddenError()));
            return;
        }
        TLMethod_feed_setChannelHidden req = new TLMethod_feed_setChannelHidden();
        req.channel = channel;
        req.hidden = hide;
        ConnectionsManager.getInstance(account).sendRequest(req, withCancellation((response, error) -> AndroidUtilities.runOnUIThread(() ->
                complete.run(error != null ? error : TLGen_Bool.boolTrue.is(response) ? null : hiddenError()))));
    }


    public static boolean includesArchive(int account) {
        return get(account).includeArchive;
    }

    public static void setIncludesArchive(int account, boolean include) {
        NewsHints.setArchiveAnswered(account);
        NewsSettings s = get(account);
        s.archiveEdited = true;
        s.includeArchive = include;
    }

    public static HashSet<Integer> getShownFolders(int account) {
        return new HashSet<>(get(account).folders);
    }

    public static void setFolders(int account, Set<Integer> offered, Set<Integer> shown) {
        setFolders(account, offered, shown, true);
    }

    static void setFolders(int account, Set<Integer> offered, Set<Integer> shown, boolean pickedAll) {
        NewsHints.setFoldersAnswered(account);
        HashSet<Integer> filter = new HashSet<>(shown);
        NewsSettings s = get(account);
        Set<Integer> scope = new HashSet<>(offered);
        if (s.partialFolderScope != null) scope.addAll(s.partialFolderScope);
        if (s.queuedSources != null && s.queuedSources.partialScope != null) {
            scope.addAll(s.queuedSources.partialScope);
        }
        Set<Integer> missing = new HashSet<>(s.folders);
        missing.addAll(scope);
        missing.removeAll(offered);
        if (!missing.isEmpty() && sourceFoldersReady(account)) {
            HashSet<Integer> valid = new HashSet<>();
            for (MessagesController.DialogFilter folder : MessagesController.getInstance(account).getDialogFilters()) {
                if (isSourceFolder(folder)) valid.add(folder.id);
            }
            missing.retainAll(valid);
        }
        for (int id : missing) if (s.folders.contains(id)) filter.add(id);
        if (pickedAll && missing.isEmpty() && filter.equals(offered)) {
            filter.clear();
            s.partialFolderScope = null;
        } else {
            s.partialFolderScope = scope;
        }
        s.foldersEdited = true;
        s.folders.clear();
        s.folders.addAll(filter);
    }

    public static int countArchivedChannels(int account) {
        MessagesController controller = MessagesController.getInstance(account);
        int count = 0;
        ArrayList<TLGen_Dialog> dialogs = controller.getDialogs(1);
        if (dialogs == null) return 0;
        for (TLGen_Dialog dialog : dialogs) {
            if (dialog == null || dialog.id >= 0) continue;
            TLGen_Chat chat = controller.getChat(-dialog.id);
            if (ChatObject.isChannelAndNotMegaGroup(chat) && !ChatObject.isNotInChat(chat)) count++;
        }
        return count;
    }

    public static boolean isSourceFolder(MessagesController.DialogFilter filter) {
        if (filter == null || filter.isDefault() || filter.locked) return false;
        int rules = MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS
            | MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_READ
            | MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_MUTED;
        return (filter.flags & rules) == 0;
    }

    public static ArrayList<MessagesController.DialogFilter> foldersWithChannels(int account) {
        MessagesController controller = MessagesController.getInstance(account);
        AccountInstance instance = AccountInstance.getInstance(account);
        ArrayList<MessagesController.DialogFilter> result = new ArrayList<>();
        ArrayList<TLGen_Dialog> all = new ArrayList<>(controller.getAllDialogs());
        for (MessagesController.DialogFilter filter : controller.getDialogFilters()) {
            if (!isSourceFolder(filter)) continue;
            for (TLGen_Dialog dialog : all) {
                if (dialog == null || dialog.id >= 0) continue;
                TLGen_Chat chat = controller.getChat(-dialog.id);
                if (!ChatObject.isChannelAndNotMegaGroup(chat)) continue;
                if (filter.includesDialog(instance, dialog.id, dialog, true)) {
                    result.add(filter);
                    break;
                }
            }
        }
        return result;
    }

    public static boolean isExcludedFromAdded(int account, long dialogId) {
        MessagesController controller = MessagesController.getInstance(account);
        TLGen_Chat chat = controller.getChat(-dialogId);
        if (chat == null || chat.in_news) return false;
        TLGen_Dialog dialog = controller.dialogs_dict.get(dialogId);
        if (dialog == null) return false;
        if (dialog.folder_id == 1 && !includesArchive(account)) return true;
        HashSet<Integer> shown = get(account).folders;
        if (shown.isEmpty()) return false;
        AccountInstance instance = AccountInstance.getInstance(account);
        for (MessagesController.DialogFilter filter : controller.getDialogFilters()) {
            if (filter == null || !shown.contains(filter.id)) continue;
            if (filter.includesDialog(instance, dialogId, dialog, true)) return false;
        }
        return true;
    }


    public static boolean isOpenAdded(int account) {
        return get(account).openAdded;
    }


    public static boolean isTranslateEnabled(int account) {
        return get(account).translateEnabled;
    }

    public static void setTranslate(int account, boolean answered, boolean enabled) {
        if (answered) NewsHints.setTranslateAnswered(account);
        NewsSettings s = get(account);
        s.editTranslation();
        s.translateEnabled = enabled;
        if (enabled && s.translationKnown && s.skipped == null) s.skipped = defaultSkippedLanguages(account);
    }

    public static String getTranslateTarget(int account) {
        return get(account).translateTarget;
    }

    public static void setTranslateTarget(int account, String code) {
        NewsSettings s = get(account);
        s.editTranslation();
        s.translateTarget = code;
    }

    public static HashSet<String> getSkippedLanguages(int account) {
        HashSet<String> skipped = get(account).skipped;
        return skipped == null ? null : new HashSet<>(skipped);
    }

    public static void setSkippedLanguages(int account, Set<String> codes) {
        NewsSettings s = get(account);
        s.editTranslation();
        s.skippedEdited = true;
        s.skipped = new HashSet<>(codes);
    }

    public static HashSet<String> defaultSkippedLanguages(int account) {
        HashSet<String> set = new HashSet<>();
        try {
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) org.telegram.messenger.ApplicationLoader.applicationContext.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            for (android.view.inputmethod.InputMethodInfo method : imm.getEnabledInputMethodList()) {
                for (android.view.inputmethod.InputMethodSubtype subtype : imm.getEnabledInputMethodSubtypeList(method, true)) {
                    if (!"keyboard".equals(subtype.getMode())) continue;
                    String tag = android.os.Build.VERSION.SDK_INT >= 24 && !TextUtils.isEmpty(subtype.getLanguageTag()) ? subtype.getLanguageTag() : subtype.getLocale();
                    String code = NewsTranslator.normalize(tag);
                    if (!code.isEmpty() && org.telegram.ui.Components.TranslateAlert2.languageName(code) != null) set.add(code);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (set.isEmpty()) set.add(NewsActivity.systemLanguage());
        set.remove(NewsTranslator.target(account));
        return set;
    }


    public static ArrayList<Long> getHiddenChannels(int account) {
        return new ArrayList<>(get(account).hidden);
    }

    public static void addHiddenChannel(int account, long chatId) {
        ArrayList<Long> hidden = get(account).hidden;
        hidden.remove(chatId);
        hidden.add(0, chatId);
    }

    public static void setHiddenChannels(int account, List<Long> chatIds) {
        NewsSettings settings = get(account);
        if (!settings.owner.current(account) || settings.pendingHidden.size() != 0) return;
        if (settings.hidden.equals(chatIds) && settings.confirmedHidden.size() == chatIds.size()
                && settings.confirmedHidden.containsAll(chatIds)) return;
        settings.confirmedHidden.clear();
        settings.confirmedHidden.addAll(chatIds);
        settings.hidden.clear();
        settings.hidden.addAll(settings.confirmedHidden);
        settings.hiddenVersion++;
        settings.saveHidden(account);
        settings.hiddenChanged(account);
    }

    public static void removeHiddenChannel(int account, long chatId) {
        get(account).hidden.remove(chatId);
    }


    private TLGen_feed_InterestCategories_interestCategories interests;
    private boolean interestsRead;

    public static TLGen_feed_InterestCategories_interestCategories getInterests(int account) {
        NewsSettings s = get(account);
        if (!s.interestsRead) {
            s.interestsRead = true;
            String value = MessagesController.getMainSettings(account).getString(s.owner.key(INTERESTS_KEY), null);
            if (value != null) {
                try {
                    SerializedData data = new SerializedData(Base64.decode(value, Base64.DEFAULT));
                    TLGen_feed_InterestCategories cached = TLGen_feed_InterestCategories.TLdeserialize(data, data.readInt32(false), false);
                    if (cached instanceof TLGen_feed_InterestCategories_interestCategories) s.interests = (TLGen_feed_InterestCategories_interestCategories) cached;
                    data.cleanup();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        return s.interests;
    }

    public static void setInterests(int account, TLGen_feed_InterestCategories_interestCategories interests) {
        if (interests == null) return;
        NewsSettings s = get(account);
        s.interestsRead = true;
        s.interests = interests;
        s.writeInterests(account);
    }

    public static void setSelectedInterests(int account, List<Integer> selected) {
        TLGen_feed_InterestCategories_interestCategories cached = getInterests(account);
        if (cached == null) return;
        cached.selected = new ArrayList<>(selected);
        get(account).writeInterests(account);
    }

    record InterestRead(long version, long serial) {}

    static InterestRead readInterests(int account) {
        NewsSettings s = get(account);
        return new InterestRead(s.interestsVersion, ++s.interestsReadSerial);
    }

    static TLGen_feed_InterestCategories_interestCategories acceptInterests(int account, InterestRead read, TLGen_feed_InterestCategories_interestCategories result) {
        NewsSettings s = get(account);
        if (s.interestsPending || read.version != s.interestsVersion || read.serial < s.acceptedInterestsRead) {
            return getInterests(account);
        }
        s.acceptedInterestsRead = read.serial;
        s.confirmedInterestsVersion = s.interestsVersion;
        setInterests(account, result);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated, INTERESTS_CHANGED);
        return result;
    }

    static long beginInterests(int account) {
        NewsSettings s = get(account);
        s.interestsPending = true;
        return ++s.interestsVersion;
    }

    static boolean finishInterests(int account, long version, List<Integer> ids, boolean success) {
        NewsSettings s = get(account);
        boolean current = s.interestsPending && s.interestsVersion == version;
        if (current) {
            s.interestsPending = false;
            s.interestsVersion++;
        }
        if (success && version > s.confirmedInterestsVersion) {
            s.confirmedInterestsVersion = version;
            setSelectedInterests(account, ids);
            NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated, INTERESTS_CHANGED);
        }
        return current;
    }

    private void writeInterests(int account) {
        SerializedData data = new SerializedData();
        interests.serializeToStream(data);
        MessagesController.getMainSettings(account).edit().putString(owner.key(INTERESTS_KEY), Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).apply();
        data.cleanup();
    }

    private static final String[] INTEREST_ORDER = {"ai", "psychology", "politics", "crypto", "biotech", "games", "sport", "health", "inspiration"};

    public static ArrayList<TLGen_feed_InterestCategory> orderInterests(List<TLGen_feed_InterestCategory> categories) {
        ArrayList<TLGen_feed_InterestCategory> ordered = new ArrayList<>(), rest = new ArrayList<>(categories);
        for (String name : INTEREST_ORDER) {
            for (int i = 0; i < rest.size(); i++) {
                TLGen_feed_InterestCategory category = rest.get(i);
                if (category.title != null && category.title.trim().equalsIgnoreCase(name)) {
                    ordered.add(category);
                    rest.remove(i);
                    break;
                }
            }
        }
        ordered.addAll(rest);
        return ordered;
    }
}
