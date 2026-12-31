/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.QrShare;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.text.TextUtils;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.SerializedData;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.tlgen.*;

import java.util.ArrayList;
import java.util.Arrays;

final class QrShareServer implements NotificationCenter.NotificationCenterDelegate {

    private static final long TEMPORARY_CODE_ROTATION = 30_000;
    private static final int TEMPORARY_CODE_MARGIN = 5;
    private static final long THEME_SAVE_DELAY = 700;
    private static final long CONTACT_TOKEN_RETRY = 5_000;
    private static final String PREF_NO_PAID_PERMANENT = "qrNoPaidPermanent";
    private static final String PREF_NO_PAID_TOKEN = "qrNoPaidToken";
    private static final String PREF_NO_PAID_URL = "qrNoPaidUrl";

    static final class Link {
        final @Nullable String url;
        final String caption;
        final boolean captionIsUsername;
        final boolean contactToken;
        final boolean self;
        final long peerId;
        final boolean themeEditable;

        Link(@Nullable String url, String caption, boolean captionIsUsername, boolean contactToken, boolean self, long peerId, boolean themeEditable) {
            this.url = url;
            this.caption = caption;
            this.captionIsUsername = captionIsUsername;
            this.contactToken = contactToken;
            this.self = self;
            this.peerId = peerId;
            this.themeEditable = themeEditable;
        }
    }

    private final int account;
    private final long sessionUserId;
    private final QrShareView view;
    private final Link link;

    private int mode = QrShareView.FEE_PAID;
    private boolean freeModeRestored;
    private @Nullable TLGen_ExportedNoPaidMessagesToken token;
    private long tokenTime;
    private int tokenRequestId;
    private @Nullable TLGen_ExportedContactToken contactToken;
    private long contactTokenRequestTime;

    private @Nullable TLGen_ShareTheme pendingTheme;
    private int themeRequestId;
    private boolean themeChangedByUser;
    private boolean backdropWaitsForIds;
    private boolean released;

    private final Runnable tick = this::tick;
    private final Runnable saveTheme = this::saveTheme;

    static Link resolveLink(int account, long userId, long chatId) {
        final MessagesController controller = MessagesController.getInstance(account);
        final String prefix = "https://" + controller.linkPrefix + "/";
        if (userId == 0 && chatId != 0) {
            final TLGen_Chat chat = controller.getChat(chatId);
            final String username = ChatObject.getPublicUsername(chat);
            if (username != null) {
                return new Link(prefix + username, username, true, false, false, -chatId, ChatObject.canChangeChatInfo(chat));
            }
            return new Link(prefix, chat != null ? chat.title : "", false, false, false, -chatId, false);
        }
        final boolean self = userId == UserConfig.getInstance(account).getClientUserId();
        final TLGen_User user = controller.getUser(userId);
        final String username = user != null ? UserObject.getPublicUsername(user) : null;
        if (username != null) {
            return new Link(prefix + username, username, true, false, self, userId, self);
        }
        if (!self) {
            return new Link(prefix, user != null ? UserObject.getUserName(user) : "", false, false, false, userId, false);
        }
        if (user != null && user.phone != null && isPhonePublic(account)) {
            final String phone = user.phone.startsWith("+") ? user.phone : "+" + user.phone;
            return new Link(prefix + phone, phone, false, false, true, userId, true);
        }
        final TLGen_ExportedContactToken cached = controller.getCachedContactToken();
        return new Link(cached != null ? cached.url : null, user != null ? UserObject.getUserName(user) : "", false, true, true, userId, true);
    }

    QrShareServer(int account, QrShareView view, Link link) {
        this.account = account;
        sessionUserId = UserConfig.getInstance(account).getClientUserId();
        this.view = view;
        this.link = link;
    }

    private boolean isCurrentSession() {
        return sessionUserId != 0 && sessionUserId == UserConfig.getInstance(account).getClientUserId();
    }

    void start() {
        if (released || !isCurrentSession()) return;
        view.setTimerOnly(link.contactToken);
        view.setTemporaryLink(link.contactToken);
        final LocalTheme local = localThemes(account).get(link.peerId);
        final TLGen_ShareTheme cached = local != null ? local.theme : memoryFullTheme();
        if (cached != null) {
            view.setInstantTheme(true);
            applyTheme(cached);
            view.setInstantTheme(false);
        }
        view.setThemeEditable(link.themeEditable);
        if (link.themeEditable) {
            view.setGiftsOwner(link.peerId);
        }
        if (!link.self) {
            view.setFeeStars(0);
            loadTheme();
            return;
        }
        NotificationCenter.getInstance(account).addWeakObserver(this, NotificationCenter.privacyRulesUpdated);
        if (link.contactToken) {
            contactToken = MessagesController.getInstance(account).getCachedContactToken();
            if (contactToken == null) {
                requestContactToken();
            } else {
                view.setLinks(contactToken.url, link.caption, false);
                view.setLinkExpires(contactToken.expires);
            }
        }
        updateFee();
        loadTheme();
        tick();
    }

    void release() {
        if (released) return;
        released = true;
        NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.privacyRulesUpdated);
        NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.userInfoDidLoad);
        NotificationCenter.getInstance(account).removeObserver(this, NotificationCenter.chatInfoDidLoad);
        AndroidUtilities.cancelRunOnUIThread(tick);
        AndroidUtilities.cancelRunOnUIThread(saveTheme);
        saveTheme();
        if (tokenRequestId != 0 && isCurrentSession()) {
            ConnectionsManager.getInstance(account).cancelRequest(tokenRequestId, true);
        }
        tokenRequestId = 0;
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (released || !isCurrentSession()) return;
        if (id == NotificationCenter.privacyRulesUpdated) {
            updateFee();
        } else if (id == NotificationCenter.userInfoDidLoad) {
            if ((Long) args[0] == link.peerId) {
                onFullTheme(((TLGen_UserFull) args[1]).share_theme);
            }
        } else if (id == NotificationCenter.chatInfoDidLoad) {
            final TLGen_ChatFull full = (TLGen_ChatFull) args[0];
            if (full != null && -full.id == link.peerId) {
                onFullTheme(full.share_theme);
            }
        }
    }

    private SharedPreferences getPrefs() {
        return MessagesController.getMainSettings(account);
    }

    private void updateFee() {
        final long stars = getFeeStars();
        view.setFeeStars(stars);
        if (stars > 0 && !freeModeRestored) {
            freeModeRestored = true;
            if (!link.contactToken && mode == QrShareView.FEE_PAID && getPrefs().getBoolean(PREF_NO_PAID_PERMANENT, false)) {
                mode = QrShareView.FEE_PERMANENT;
                view.restoreFreeMode(false);
                token = getCachedPermanentToken();
                if (token != null) {
                    view.setFreeLink(getFreeLink(token));
                }
                requestToken(false, false);
            }
        }
    }

    private long getFeeStars() {
        return getPaidMessagesStars();
    }

    private long getPaidMessagesStars() {
        final TLGen_GlobalPrivacySettings settings = ContactsController.getInstance(account).getGlobalPrivacySettings();
        if (settings == null) {
            ContactsController.getInstance(account).loadGlobalPrivacySetting();
            return 0;
        }
        return settings.noncontact_peers_paid_stars;
    }

    private void tick() {
        AndroidUtilities.cancelRunOnUIThread(tick);
        if (released || !isCurrentSession()) {
            return;
        }
        if (mode == QrShareView.FEE_TIMER && isTemporaryCodeDue()) {
            requestToken(false, true);
        }
        if (link.contactToken && (contactToken == null || System.currentTimeMillis() / 1000 >= contactToken.expires)
            && SystemClock.elapsedRealtime() - contactTokenRequestTime >= CONTACT_TOKEN_RETRY) {
            requestContactToken();
        }
        AndroidUtilities.runOnUIThread(tick, 1000);
    }

    private void requestContactToken() {
        contactTokenRequestTime = SystemClock.elapsedRealtime();
        MessagesController.getInstance(account).requestContactToken(token -> {
            if (released || !isCurrentSession() || token == null) {
                return;
            }
            contactToken = token;
            contactTokenRequestTime = 0;
            view.setLinks(token.url, link.caption, false);
            view.setLinkExpires(token.expires);
        });
    }

    void onFeeMode(int newMode) {
        if (released || !isCurrentSession()) return;
        if (mode == newMode) {
            return;
        }
        if (link.contactToken && newMode == QrShareView.FEE_PERMANENT) {
            newMode = QrShareView.FEE_TIMER;
        }
        mode = newMode;
        getPrefs().edit().putBoolean(PREF_NO_PAID_PERMANENT, mode == QrShareView.FEE_PERMANENT).apply();
        if (mode == QrShareView.FEE_PAID) {
            if (tokenRequestId != 0) {
                ConnectionsManager.getInstance(account).cancelRequest(tokenRequestId, true);
                tokenRequestId = 0;
            }
            return;
        }
        if (mode == QrShareView.FEE_PERMANENT) {
            final TLGen_ExportedNoPaidMessagesToken cached = getCachedPermanentToken();
            if (cached != null) {
                token = cached;
                view.setFreeLink(getFreeLink(cached));
            }
        }
        requestToken(false, mode == QrShareView.FEE_TIMER);
    }

    void onResetCode() {
        if (released || !isCurrentSession()) return;
        requestToken(true, mode == QrShareView.FEE_TIMER);
    }

    private boolean isTemporaryCodeDue() {
        if (tokenRequestId != 0) {
            return false;
        }
        return token == null || SystemClock.elapsedRealtime() - tokenTime >= TEMPORARY_CODE_ROTATION
            || isTemporary(token) && ConnectionsManager.getInstance(account).getCurrentTime() >= token.expires - TEMPORARY_CODE_MARGIN;
    }

    private static boolean isTemporary(@Nullable TLGen_ExportedNoPaidMessagesToken token) {
        return token != null && token.expires != 0;
    }

    private void requestToken(boolean revoke, boolean temporary) {
        if (released || !isCurrentSession()) return;
        if (tokenRequestId != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(tokenRequestId, true);
        }
        final TLMethod_contacts_exportNoPaidMessagesToken req = new TLMethod_contacts_exportNoPaidMessagesToken();
        req.revoke = revoke;
        req.temporary = temporary;
        final int[] requestId = new int[1];
        requestId[0] = tokenRequestId = ConnectionsManager.getInstance(account).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            if (tokenRequestId != requestId[0] || released || !isCurrentSession()) {
                return;
            }
            tokenRequestId = 0;
            if (res == null) {
                final String error = err != null ? err.text : null;
                FileLog.e("QrShare: exportNoPaidMessagesToken " + error);
                if (token == null || isTemporary(token) != temporary) {
                    mode = QrShareView.FEE_PAID;
                    getPrefs().edit().putBoolean(PREF_NO_PAID_PERMANENT, false).apply();
                    view.cancelFree(error);
                } else if (error != null) {
                    view.showError(error);
                }
                return;
            }
            if (mode == QrShareView.FEE_PAID || temporary != (mode == QrShareView.FEE_TIMER)) {
                return;
            }
            if (!isTemporary(res)) {
                getPrefs().edit().putString(PREF_NO_PAID_TOKEN, res.token).putString(PREF_NO_PAID_URL, res.url).apply();
            }
            token = res;
            tokenTime = SystemClock.elapsedRealtime();
            view.setFreeLink(getFreeLink(res));
        });
    }

    @Nullable
    private TLGen_ExportedNoPaidMessagesToken getCachedPermanentToken() {
        final String cachedToken = getPrefs().getString(PREF_NO_PAID_TOKEN, null);
        if (TextUtils.isEmpty(cachedToken)) {
            return null;
        }
        final TLGen_ExportedNoPaidMessagesToken cached = new TLGen_ExportedNoPaidMessagesToken_exportedNoPaidMessagesToken();
        cached.token = cachedToken;
        cached.url = getPrefs().getString(PREF_NO_PAID_URL, null);
        return cached;
    }

    @Nullable
    private String getFreeLink(TLGen_ExportedNoPaidMessagesToken token) {
        if (!TextUtils.isEmpty(token.url) || link.url == null || link.contactToken) {
            return TextUtils.isEmpty(token.url) ? null : token.url;
        }
        return link.url + "?free=" + token.token;
    }


    private void loadTheme() {
        final MessagesController controller = MessagesController.getInstance(account);
        if (link.peerId > 0) {
            final TLGen_User user = controller.getUser(link.peerId);
            if (user == null) {
                return;
            }
            NotificationCenter.getInstance(account).addWeakObserver(this, NotificationCenter.userInfoDidLoad);
            controller.loadUserInfo(user, true, 0);
        } else {
            final TLGen_Chat chat = controller.getChat(-link.peerId);
            if (chat == null) {
                return;
            }
            NotificationCenter.getInstance(account).addWeakObserver(this, NotificationCenter.chatInfoDidLoad);
            MessagesStorage.getInstance(account).loadChatInfo(chat.id, ChatObject.isChannel(chat), null, true, false);
        }
    }

    private void onFullTheme(@Nullable TLGen_ShareTheme res) {
        if (released || !isCurrentSession()) {
            return;
        }
        final TLGen_ShareTheme theme = themeOf(res);
        final LocalTheme local = localThemes(account).get(link.peerId);
        if (local != null) {
            if (same(theme, local.theme)) {
                localThemes(account).remove(link.peerId);
            } else if (local.savedAt == 0 || SystemClock.elapsedRealtime() - local.savedAt < LOCAL_THEME_HOLD) {
                putFullTheme(local.theme);
                return;
            } else {
                localThemes(account).remove(link.peerId);
            }
        }
        if (themeChangedByUser) {
            return;
        }
        if (loadedTheme == null) {
            view.setInstantTheme(true);
            applyTheme(theme);
            view.setInstantTheme(false);
        } else if (!same(theme, loadedTheme)) {
            applyTheme(theme);
        }
    }

    @Nullable
    private TLGen_ShareTheme memoryFullTheme() {
        final MessagesController controller = MessagesController.getInstance(account);
        if (link.peerId > 0) {
            final TLGen_UserFull full = controller.getUserFull(link.peerId);
            return full != null ? themeOf(full.share_theme) : null;
        }
        final TLGen_ChatFull full = controller.getChatFull(-link.peerId);
        return full != null ? themeOf(full.share_theme) : null;
    }

    private void putFullTheme(TLGen_ShareTheme theme) {
        final MessagesController controller = MessagesController.getInstance(account);
        if (link.peerId > 0) {
            final TLGen_UserFull full = controller.getUserFull(link.peerId);
            if (full != null) {
                full.share_theme = theme;
                MessagesStorage.getInstance(account).updateUserInfo(full, false);
            }
        } else {
            final TLGen_ChatFull full = controller.getChatFull(-link.peerId);
            if (full != null) {
                full.share_theme = theme;
                MessagesStorage.getInstance(account).updateChatInfo(full, false);
            }
        }
    }

    private static TLGen_ShareTheme themeOf(@Nullable TLGen_ShareTheme theme) {
        return theme != null ? theme : new TLGen_ShareTheme_shareThemeDefault();
    }

    private static boolean same(@Nullable TLObject a, @Nullable TLObject b) {
        if (a == null || b == null) {
            return a == b;
        }
        final byte[] x = toBytes(a), y = toBytes(b);
        return x != null && Arrays.equals(x, y);
    }

    @Nullable
    private static byte[] toBytes(TLObject object) {
        try {
            final SerializedData data = new SerializedData(object.getObjectSize());
            object.serializeToStream(data);
            final byte[] bytes = data.toByteArray();
            data.cleanup();
            return bytes;
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }

    private static final class LocalTheme {
        TLGen_ShareTheme theme;
        long savedAt;
    }

    private static final long LOCAL_THEME_HOLD = 10_000;

    @SuppressWarnings("unchecked")
    private static final android.util.LongSparseArray<LocalTheme>[] localThemes = new android.util.LongSparseArray[UserConfig.MAX_ACCOUNT_COUNT];

    private static final long[] localThemeUsers = new long[UserConfig.MAX_ACCOUNT_COUNT];

    private static android.util.LongSparseArray<LocalTheme> localThemes(int account) {
        final long userId = UserConfig.getInstance(account).getClientUserId();
        if (localThemes[account] == null || localThemeUsers[account] != userId) {
            localThemeUsers[account] = userId;
            localThemes[account] = new android.util.LongSparseArray<>();
        }
        return localThemes[account];
    }

    private @Nullable TLGen_ShareTheme loadedTheme;

    @Nullable
    private TLGen_InputPeer getInputPeer() {
        if (link.self) {
            return new TLGen_InputPeer_inputPeerSelf();
        }
        final TLGen_InputPeer peer = MessagesController.getInstance(account).getInputPeer(link.peerId);
        return peer instanceof TLGen_InputPeer_inputPeerEmpty ? null : peer;
    }

    void onPaletteChanged() {
        if (released || !isCurrentSession()) {
            return;
        }
        if (backdropWaitsForIds) {
            onThemeChanged();
        } else if (!themeChangedByUser && loadedTheme instanceof TLGen_ShareTheme_shareThemeEmojiBackdrop
            && (((TLGen_ShareTheme_shareThemeEmojiBackdrop) loadedTheme).flags & 1) != 0) {
            applyTheme(loadedTheme);
        }
    }

    private void applyTheme(TLGen_ShareTheme theme) {
        loadedTheme = theme;
        if (theme instanceof TLGen_ShareTheme_shareThemeGift && ((TLGen_ShareTheme_shareThemeGift) theme).stargift instanceof TL_stars.TL_starGiftUnique) {
            view.applyThemeGift((TL_stars.TL_starGiftUnique) ((TLGen_ShareTheme_shareThemeGift) theme).stargift);
        } else if (theme instanceof TLGen_ShareTheme_shareThemeEmojiBackdrop) {
            final TLGen_ShareTheme_shareThemeEmojiBackdrop t = (TLGen_ShareTheme_shareThemeEmojiBackdrop) theme;
            view.applyThemeEmojiBackdrop((t.flags & 1) != 0, t.backdrop_id, (t.flags & 2) != 0 ? t.emojis : null);
        } else {
            view.applyThemeDefault();
        }
    }

    void onThemeChanged() {
        if (released || !isCurrentSession()) return;
        themeChangedByUser = true;
        backdropWaitsForIds = false;
        if (!link.themeEditable) {
            return;
        }
        final TLGen_ShareTheme theme;
        TLGen_ShareTheme shown = null;
        final TL_stars.TL_starGiftUnique gift = view.getThemeGift();
        final ArrayList<TLRPC.Reaction> emoji = view.getPickedEmoji();
        if (gift != null) {
            final TLGen_InputSavedStarGift input = getInputGift(gift);
            if (input == null) {
                cancelThemeSave();
                return;
            }
            final TLGen_ShareTheme_inputShareThemeGift giftTheme = new TLGen_ShareTheme_inputShareThemeGift();
            giftTheme.stargift = input;
            theme = giftTheme;
            final TLGen_ShareTheme_shareThemeGift shownGift = new TLGen_ShareTheme_shareThemeGift();
            shownGift.stargift = gift;
            shown = shownGift;
        } else {
            final int index = view.getThemeBackdropIndex();
            final boolean backdrop = index >= 0 && !view.isDefaultBackdrop(index);
            if (backdrop && Backdrops.IDS == null) {
                cancelThemeSave();
                backdropWaitsForIds = true;
                return;
            }
            if (!backdrop && emoji.isEmpty()) {
                theme = new TLGen_ShareTheme_shareThemeDefault();
            } else {
                final TLGen_ShareTheme_shareThemeEmojiBackdrop t = new TLGen_ShareTheme_shareThemeEmojiBackdrop();
                if (backdrop) {
                    t.flags |= 1;
                    t.backdrop_id = Backdrops.IDS[index];
                }
                if (!emoji.isEmpty()) {
                    t.flags |= 2;
                    t.emojis = emoji;
                }
                theme = t;
            }
        }
        loadedTheme = shown != null ? shown : theme;
        final LocalTheme local = new LocalTheme();
        local.theme = loadedTheme;
        localThemes(account).put(link.peerId, local);
        putFullTheme(loadedTheme);
        pendingTheme = theme;
        AndroidUtilities.cancelRunOnUIThread(saveTheme);
        AndroidUtilities.runOnUIThread(saveTheme, THEME_SAVE_DELAY);
    }

    @Nullable
    private TLGen_InputSavedStarGift getInputGift(TL_stars.TL_starGiftUnique gift) {
        if (link.self) {
            if (TextUtils.isEmpty(gift.slug)) {
                return null;
            }
            final TLGen_InputSavedStarGift_inputSavedStarGiftSlug input = new TLGen_InputSavedStarGift_inputSavedStarGiftSlug();
            input.slug = gift.slug;
            return input;
        }
        final long savedId = view.getThemeGiftSavedId();
        final TLGen_InputPeer peer = getInputPeer();
        if (savedId == 0 || peer == null) {
            return null;
        }
        final TLGen_InputSavedStarGift_inputSavedStarGiftChat input = new TLGen_InputSavedStarGift_inputSavedStarGiftChat();
        input.peer = peer;
        input.saved_id = savedId;
        return input;
    }

    private void cancelThemeSave() {
        pendingTheme = null;
        AndroidUtilities.cancelRunOnUIThread(saveTheme);
        final LocalTheme local = localThemes(account).get(link.peerId);
        if (local != null && local.savedAt == 0) {
            localThemes(account).remove(link.peerId);
        }
    }

    private void saveTheme() {
        if (!isCurrentSession()) { pendingTheme = null; return; }
        if (pendingTheme == null) {
            return;
        }
        final TLMethod_messages_setShareTheme req = new TLMethod_messages_setShareTheme();
        req.peer = getInputPeer();
        req.theme = pendingTheme;
        pendingTheme = null;
        if (req.peer == null) {
            return;
        }
        if (themeRequestId != 0) {
            ConnectionsManager.getInstance(account).cancelRequest(themeRequestId, true);
        }
        final int[] requestId = new int[1];
        final LocalTheme sent = localThemes(account).get(link.peerId);
        final int account = this.account;
        final long peerId = link.peerId;
        requestId[0] = themeRequestId = ConnectionsManager.getInstance(account).sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
            if (!isCurrentSession()) return;
            if (themeRequestId == requestId[0]) {
                themeRequestId = 0;
            }
            if (sent != null && localThemes(account).get(peerId) == sent) {
                if (err == null) {
                    sent.savedAt = SystemClock.elapsedRealtime();
                } else {
                    localThemes(account).remove(peerId);
                }
            }
            if (err != null) {
                FileLog.e("QrShare: setShareTheme " + err.text);
                if (!released) {
                    view.showError(err.text);
                }
            }
        });
    }


    private static boolean isPhonePublic(int account) {
        ArrayList<TLGen_PrivacyRule> rules = ContactsController.getInstance(account).getPrivacyRules(ContactsController.PRIVACY_RULES_TYPE_PHONE);
        if (rules == null) {
            return false;
        }
        int type = 2;
        for (TLGen_PrivacyRule rule : rules) {
            if (rule instanceof TLGen_PrivacyRule_privacyValueAllowAll) {
                type = 0;
                break;
            } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowAll) {
                type = 2;
                break;
            } else if (rule instanceof TLGen_PrivacyRule_privacyValueAllowContacts) {
                type = 1;
                break;
            }
        }
        if (type == 2) {
            rules = ContactsController.getInstance(account).getPrivacyRules(ContactsController.PRIVACY_RULES_TYPE_ADDED_BY_PHONE);
            if (rules == null || rules.isEmpty()) {
                return true;
            }
            for (TLGen_PrivacyRule rule : rules) {
                if (rule instanceof TLGen_PrivacyRule_privacyValueAllowAll) {
                    return true;
                } else if (rule instanceof TLGen_PrivacyRule_privacyValueDisallowAll || rule instanceof TLGen_PrivacyRule_privacyValueAllowContacts) {
                    return false;
                }
            }
        }
        return type == 0 || type == 1;
    }
}
