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
import org.telegram.tgnet.tl.TL_feed;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class NewsSettings {

    public static final int CARD_NONE = 0, CARD_ARCHIVE = 1, CARD_FOLDERS = 2;

    private static final String CACHE_KEY = "news_settings_cache";
    private static final String INTERESTS_KEY = "news_interests_cache";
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
        if (owner.current(account)) read(account);
    }

    private static NewsSettings get(int account) {
        NewsSettings settings = instances[account];
        if (settings == null || !settings.owner.current(account)) {
            instances[account] = settings = new NewsSettings(account);
        }
        return settings;
    }

    private boolean includeArchive = true;
    private final HashSet<Integer> folders = new HashSet<>();
    private boolean openAdded;
    private boolean translateEnabled;
    private String translateTarget;
    private HashSet<String> skipped;
    private final ArrayList<Long> hidden = new ArrayList<>();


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
        data.writeBool(includeArchive);
        data.writeInt32(folders.size());
        for (int id : folders) data.writeInt32(id);
        data.writeBool(openAdded);
        data.writeBool(translateEnabled);
        data.writeString(translateTarget == null ? "" : translateTarget);
        data.writeBool(skipped != null);
        if (skipped != null) {
            data.writeInt32(skipped.size());
            for (String code : skipped) data.writeString(code);
        }
        MessagesController.getMainSettings(account).edit().putString(owner.key(CACHE_KEY), Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).apply();
        data.cleanup();
    }

    public static void apply(int account, TL_feed.FeedSettings settings) {
        apply(account, settings, Owner.capture(account));
    }

    private static void apply(int account, TL_feed.FeedSettings settings, Owner requestOwner) {
        if (settings == null || !requestOwner.current(account)) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> apply(account, settings, requestOwner));
            return;
        }
        if (settings.exclude_archive) NewsHints.setArchiveAnswered(account);
        if (!settings.filter_ids.isEmpty()) NewsHints.setFoldersAnswered(account);
        if (!TextUtils.isEmpty(settings.for_you_translate_to_lang)) NewsHints.setTranslateAnswered(account);
        NewsSettings s = get(account);
        boolean include = !settings.exclude_archive;
        HashSet<Integer> filter = new HashSet<>(settings.filter_ids);
        String to = settings.for_you_translate_to_lang;
        boolean enabled = !TextUtils.isEmpty(to);
        HashSet<String> skip = settings.for_you_do_not_translate_langs == null ? null : new HashSet<>(settings.for_you_do_not_translate_langs);
        boolean changed = include != s.includeArchive || !filter.equals(s.folders) || settings.open_added != s.openAdded
            || enabled != s.translateEnabled || enabled && !to.equals(s.translateTarget)
            || (skip == null ? s.skipped != null : !skip.equals(s.skipped));
        if (!changed) return;
        s.includeArchive = include;
        s.folders.clear();
        s.folders.addAll(filter);
        s.openAdded = settings.open_added;
        s.translateEnabled = enabled;
        if (enabled) s.translateTarget = to;
        s.skipped = skip;
        s.write(account);
        NotificationCenter.getInstance(account).postNotificationName(NotificationCenter.newsSettingsUpdated);
    }

    public static TL_feed.FeedSettings settingsOf(TL_feed.FeedMessages response) {
        if (response instanceof TL_feed.TL_feedMessages) return ((TL_feed.TL_feedMessages) response).settings;
        if (response instanceof TL_feed.TL_feedMessagesNotModified) return ((TL_feed.TL_feedMessagesNotModified) response).settings;
        return null;
    }


    public static void load(int account) {
        Owner requestOwner = Owner.capture(account);
        ConnectionsManager.getInstance(account).sendRequest(new TL_feed.TL_feed_getSettings(), (response, error) -> {
            if (response instanceof TL_feed.FeedSettings) apply(account, (TL_feed.FeedSettings) response, requestOwner);
        });
    }

    public static void saveSources(int account, Utilities.Callback<Boolean> done) {
        NewsSettings s = get(account);
        TL_feed.TL_feed_getFeed req = new TL_feed.TL_feed_getFeed();
        req.filter_id = 0;
        req.limit = 1;
        req.settings = new TL_feed.FeedSourcesSettings();
        req.settings.exclude_archive = !s.includeArchive;
        req.settings.filter_ids = new ArrayList<>(s.folders);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!s.owner.current(account)) return;
            TL_feed.FeedSettings settings = response instanceof TL_feed.FeedMessages ? settingsOf((TL_feed.FeedMessages) response) : null;
            apply(account, settings);
            if (done != null) done.run(settings != null);
        }));
    }

    public static void saveForYou(int account, Utilities.Callback<Boolean> done) {
        NewsSettings s = get(account);
        TL_feed.TL_feed_setForYouSettings req = new TL_feed.TL_feed_setForYouSettings();
        if (s.translateEnabled) req.translate_to_lang = NewsTranslator.target(account);
        req.do_not_translate_langs = s.skipped == null ? new ArrayList<>() : new ArrayList<>(s.skipped);
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!s.owner.current(account)) return;
            boolean ok = response instanceof TL_feed.FeedSettings;
            if (ok) apply(account, (TL_feed.FeedSettings) response);
            if (done != null) done.run(ok);
        }));
    }

    public static void setSelectedTab(int account, boolean added) {
        NewsSettings s = get(account);
        if (s.openAdded == added) return;
        s.openAdded = added;
        s.write(account);
        TL_feed.TL_feed_setSelectedTab req = new TL_feed.TL_feed_setSelectedTab();
        req.open_added = added;
        Owner requestOwner = s.owner;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> {
            if (response instanceof TL_feed.FeedSettings) apply(account, (TL_feed.FeedSettings) response, requestOwner);
        });
    }

    public static void setChannelHidden(int account, long chatId, boolean hide, Utilities.Callback<TLRPC.TL_error> done) {
        Owner requestOwner = Owner.capture(account);
        if (hide) addHiddenChannel(account, chatId);
        else removeHiddenChannel(account, chatId);
        MessagesController controller = MessagesController.getInstance(account);
        if (controller.getChat(chatId) == null) {
            TLRPC.Chat chat = org.telegram.messenger.MessagesStorage.getInstance(account).getChatSync(chatId);
            if (chat != null) controller.putChat(chat, true);
        }
        TLRPC.InputChannel channel = controller.getInputChannel(chatId);
        if (channel == null || channel instanceof TLRPC.TL_inputChannelEmpty) return;
        TL_feed.TL_feed_setChannelHidden req = new TL_feed.TL_feed_setChannelHidden();
        req.channel = channel;
        req.hidden = hide;
        ConnectionsManager.getInstance(account).sendRequest(req, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (!requestOwner.current(account)) return;
            if (error != null && hide && "HIDDEN_CHANNELS_LIMIT".equals(error.text)) removeHiddenChannel(account, chatId);
            if (done != null) done.run(error);
        }));
    }


    public static boolean includesArchive(int account) {
        return get(account).includeArchive;
    }

    public static void setIncludesArchive(int account, boolean include) {
        NewsHints.setArchiveAnswered(account);
        NewsSettings s = get(account);
        s.includeArchive = include;
        s.write(account);
    }

    public static HashSet<Integer> getShownFolders(int account) {
        return new HashSet<>(get(account).folders);
    }

    public static void setFolders(int account, Set<Integer> offered, Set<Integer> shown) {
        NewsHints.setFoldersAnswered(account);
        HashSet<Integer> filter = new HashSet<>(shown);
        if (filter.containsAll(offered)) filter.clear();
        NewsSettings s = get(account);
        s.folders.clear();
        s.folders.addAll(filter);
        s.write(account);
    }

    public static int countArchivedChannels(int account) {
        MessagesController controller = MessagesController.getInstance(account);
        int count = 0;
        ArrayList<TLRPC.Dialog> dialogs = controller.getDialogs(1);
        if (dialogs == null) return 0;
        for (TLRPC.Dialog dialog : dialogs) {
            if (dialog == null || dialog.id >= 0) continue;
            TLRPC.Chat chat = controller.getChat(-dialog.id);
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
        ArrayList<TLRPC.Dialog> all = new ArrayList<>(controller.getAllDialogs());
        for (MessagesController.DialogFilter filter : controller.getDialogFilters()) {
            if (!isSourceFolder(filter)) continue;
            for (TLRPC.Dialog dialog : all) {
                if (dialog == null || dialog.id >= 0) continue;
                TLRPC.Chat chat = controller.getChat(-dialog.id);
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
        TLRPC.Chat chat = controller.getChat(-dialogId);
        if (chat == null || chat.in_news) return false;
        TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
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
        s.translateEnabled = enabled;
        s.write(account);
    }

    public static String getTranslateTarget(int account) {
        return get(account).translateTarget;
    }

    public static void setTranslateTarget(int account, String code) {
        NewsSettings s = get(account);
        s.translateTarget = code;
        s.write(account);
    }

    public static HashSet<String> getSkippedLanguages(int account) {
        HashSet<String> skipped = get(account).skipped;
        return skipped == null ? null : new HashSet<>(skipped);
    }

    public static void setSkippedLanguages(int account, Set<String> codes) {
        NewsSettings s = get(account);
        s.skipped = new HashSet<>(codes);
        s.write(account);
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
        ArrayList<Long> hidden = get(account).hidden;
        hidden.clear();
        hidden.addAll(chatIds);
    }

    public static void removeHiddenChannel(int account, long chatId) {
        get(account).hidden.remove(chatId);
    }


    private TL_feed.TL_interestCategories interests;
    private boolean interestsRead;

    public static TL_feed.TL_interestCategories getInterests(int account) {
        NewsSettings s = get(account);
        if (!s.interestsRead) {
            s.interestsRead = true;
            String value = MessagesController.getMainSettings(account).getString(s.owner.key(INTERESTS_KEY), null);
            if (value != null) {
                try {
                    SerializedData data = new SerializedData(Base64.decode(value, Base64.DEFAULT));
                    TL_feed.InterestCategories cached = TL_feed.InterestCategories.TLdeserialize(data, data.readInt32(false), false);
                    if (cached instanceof TL_feed.TL_interestCategories) s.interests = (TL_feed.TL_interestCategories) cached;
                    data.cleanup();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
        return s.interests;
    }

    public static void setInterests(int account, TL_feed.TL_interestCategories interests) {
        if (interests == null) return;
        NewsSettings s = get(account);
        s.interestsRead = true;
        s.interests = interests;
        s.writeInterests(account);
    }

    public static void setSelectedInterests(int account, List<Integer> selected) {
        TL_feed.TL_interestCategories cached = getInterests(account);
        if (cached == null) return;
        cached.selected = new ArrayList<>(selected);
        get(account).writeInterests(account);
    }

    private void writeInterests(int account) {
        SerializedData data = new SerializedData();
        interests.serializeToStream(data);
        MessagesController.getMainSettings(account).edit().putString(owner.key(INTERESTS_KEY), Base64.encodeToString(data.toByteArray(), Base64.NO_WRAP)).apply();
        data.cleanup();
    }

    private static final String[] INTEREST_ORDER = {"ai", "psychology", "politics", "crypto", "biotech", "games", "sport", "health", "inspiration"};

    public static ArrayList<TL_feed.InterestCategory> orderInterests(List<TL_feed.InterestCategory> categories) {
        ArrayList<TL_feed.InterestCategory> ordered = new ArrayList<>(), rest = new ArrayList<>(categories);
        for (String name : INTEREST_ORDER) {
            for (int i = 0; i < rest.size(); i++) {
                TL_feed.InterestCategory category = rest.get(i);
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
