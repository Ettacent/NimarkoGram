/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import static app.nimarkogram.messenger.preferences.SettingsSearchIndex.*;

import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UItem;

import java.util.List;
import java.util.Locale;

public final class SettingsLinks {
    static final String CHANNEL = "NimarkoProject";
    static final String CHANNEL_URL = "https://t.me/" + CHANNEL;

    private static String key(int screen) {
        return switch (screen) {
            case SCREEN_GENERAL -> "general";
            case SCREEN_APPEARANCE -> "appearance";
            case SCREEN_CHATS -> "chats";
            case SCREEN_CAMERA -> "camera";
            case SCREEN_PRIVACY -> "privacy";
            case SCREEN_PLUGINS -> "plugins";
            case SCREEN_MEDIA -> "media";
            case SCREEN_BANNERS -> "banners";
            case SCREEN_BYPASS -> "bypass";
            case SCREEN_TEXT_ANIMATION -> "text";
            case SCREEN_INFO_CARDS -> "cards";
            case SCREEN_ADVANCED -> "advanced";
            case SCREEN_FOLDERS -> "folders";
            case SCREEN_BOTTOM_TABS -> "tabs";
            case SCREEN_MESSAGES_PROFILES -> "profiles";
            case SCREEN_MESSAGE_MENU -> "menu";
            case SCREEN_MESSAGE_MENU_ITEMS -> "items";
            case SCREEN_MESSAGE_MENU_ORDER -> "order";
            case SCREEN_MESSAGE_FILTERS -> "filters";
            case SCREEN_RECENT -> "recent";
            case SCREEN_WHITELIST -> "wl";
            case SCREEN_PLUGIN_SETTINGS -> "modules";
            case SCREEN_ROUND_VIDEO -> "round";
            case SCREEN_ABOUT -> "about";
            case ACTION_SOURCE -> "code";
            case ACTION_UPDATES -> "updates";
            case ACTION_RESTART -> "restart";
            default -> null;
        };
    }

    private static String normalize(String value) {
        String token = value.toLowerCase(Locale.ROOT);
        if (token.startsWith("nimarko_")) token = token.substring(8);
        return switch (token) {
            case "wsbypass" -> "bypass";
            case "textanim" -> "text";
            case "infocards" -> "cards";
            case "debug" -> "advanced";
            case "source_code" -> "code";
            case "messages" -> "chats";
            case "messages_profiles" -> "profiles";
            case "message_menu", "messages_menu" -> "menu";
            case "settings" -> "main";
            default -> token;
        };
    }

    private static String section(BaseFragment owner, int itemId) {
        if (owner instanceof GeneralPreferencesActivity) {
            return switch (itemId) {
                case GeneralPreferencesActivity.openSystemRow -> "system";
                case GeneralPreferencesActivity.openNotificationsRow -> "notifications";
                case GeneralPreferencesActivity.openConnectionRow -> "connection";
                case GeneralPreferencesActivity.openBackupRow -> "backup";
                default -> null;
            };
        }
        if (owner instanceof AppearancePreferencesActivity) {
            return switch (itemId) {
                case AppearancePreferencesActivity.foldersRow -> "folders";
                case AppearancePreferencesActivity.bottomTabsRow -> "tabs";
                case AppearancePreferencesActivity.messagesAndProfilesRow -> "profiles";
                case AppearancePreferencesActivity.openNavigationRow -> "navigation";
                case AppearancePreferencesActivity.openInterfaceRow -> "effects";
                case AppearancePreferencesActivity.openChatRow -> "bubbles";
                case AppearancePreferencesActivity.openAvatarsRow -> "avatars";
                default -> null;
            };
        }
        if (itemId == 206 && app.nimarkogram.messenger.distribution.ClientRelays.isSettings(owner, false)) return "wl";
        if (owner instanceof CameraPreferencesActivity && itemId == CameraPreferencesActivity.roundVideoSettingsRow) {
            return "round";
        }
        if (owner instanceof MessageMenuPreferencesActivity) {
            return switch (itemId) {
                case MessageMenuPreferencesActivity.SETTING_ITEMS -> "items";
                case MessageMenuPreferencesActivity.SETTING_ORDER -> "order";
                default -> null;
            };
        }
        if (owner instanceof ChatsPreferencesActivity) {
            return switch (itemId) {
                case ChatsPreferencesActivity.messageAppearanceRow -> "profiles";
                case ChatsPreferencesActivity.messageFilterRow -> "filters";
                case ChatsPreferencesActivity.chatAppearanceRow -> "bubbles";
                case ChatsPreferencesActivity.messageMenuRow -> "menu";
                case ChatsPreferencesActivity.openChatListRow -> "list";
                case ChatsPreferencesActivity.openInputRow -> "input";
                case ChatsPreferencesActivity.openGesturesRow -> "gestures";
                case ChatsPreferencesActivity.openMediaRow -> "playback";
                case ChatsPreferencesActivity.openReactionsRow -> "reactions";
                case ChatsPreferencesActivity.openNotificationsRow -> "alerts";
                case ChatsPreferencesActivity.openToolsRow -> "tools";
                default -> null;
            };
        }
        return null;
    }

    static void bindControlTitles(BaseFragment owner, int screen, List<UItem> items) {
        for (int i = 0; i < items.size(); i++) {
            UItem header = items.get(i);
            if (header == null || header.viewType != UniversalAdapter.VIEW_TYPE_HEADER || header.bind != null) continue;
            UItem control = i + 1 < items.size() ? items.get(i + 1) : null;
            boolean link = control != null && (control.viewType == UniversalAdapter.VIEW_TYPE_INTSLIDE
                    || screen == SCREEN_CAMERA && control.id == CameraPreferencesActivity.cameraTypeSelectorRow);
            int id = link ? control.id : 0;
            header.bind = view -> {
                if (view instanceof HeaderCell cell && cell.getTextView() != null) {
                    View title = cell.getTextView();
                    title.setOnLongClickListener(id > 0 ? v -> shareSetting(owner, v, screen, id) : null);
                    title.setLongClickable(id > 0);
                }
            };
        }
    }

    static String entryUrl(Entry entry, int account) {
        if (entry == null || !isAvailable(entry, account)) return null;
        String name = key(entry.screen);
        if (name == null) return null;
        return CHANNEL_URL + "?s=" + name + (entry.itemId > 0 ? "." + entry.itemId : "");
    }

    static String url(BaseFragment owner, UItem item) {
        if (item == null) return null;
        if (owner instanceof MainPreferencesActivity && item.object instanceof Entry entry) {
            return entryUrl(entry, owner.getCurrentAccount());
        }
        String alias = item.getLinkAlias();
        if (!TextUtils.isEmpty(alias) && alias.startsWith("nimarko_")) {
            return CHANNEL_URL + "?s=" + normalize(alias);
        }
        String group = section(owner, item.id);
        if (group != null) return CHANNEL_URL + "?s=" + group;
        Entry entry = indexedRow(owner, item);
        return entryUrl(entry, owner.getCurrentAccount());
    }

    static boolean shareMessageSetting(BaseFragment owner, View view, int settingId) {
        return shareSetting(owner, view, SCREEN_MESSAGES_PROFILES, settingId);
    }

    static boolean shareSetting(BaseFragment owner, View view, int screen, int settingId) {
        String name = key(screen);
        if (view == null || name == null || settingId <= 0) return false;
        for (Entry entry : entries()) {
            if (entry.screen == screen && entry.itemId == settingId && isAvailable(entry, owner.getCurrentAccount())) {
                BasePreferencesActivity.showCopyLinkOptions(owner, view, CHANNEL_URL + "?s=" + name + "." + settingId);
                return true;
            }
        }
        return false;
    }

    public static boolean share(BaseFragment owner, UItem item, View view) {
        String url = url(owner, item);
        if (url == null || view == null) return false;
        BasePreferencesActivity.showCopyLinkOptions(owner, view, url);
        return true;
    }

    static String token(Uri uri) {
        if (uri != null && uri.isOpaque() && "tg".equalsIgnoreCase(uri.getScheme())) {
            String encoded = uri.getEncodedSchemeSpecificPart();
            if (uri.getFragment() != null || encoded == null || !encoded.regionMatches(true, 0, "resolve?", 0, 8)) return null;
            uri = Uri.parse("tg://" + encoded);
        }
        if (uri == null || !uri.isHierarchical() || uri.getUserInfo() != null
                || uri.getPort() != -1 || uri.getFragment() != null) return null;
        String scheme = uri.getScheme(), host = uri.getHost(), path = uri.getEncodedPath();
        if ("tg".equalsIgnoreCase(scheme)) {
            if (!"resolve".equalsIgnoreCase(host) || !TextUtils.isEmpty(path)
                    || uri.getQueryParameters("domain").size() != 1
                    || !CHANNEL.equalsIgnoreCase(uri.getQueryParameter("domain"))) return null;
        } else if ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) {
            if ((CHANNEL + ".t.me").equalsIgnoreCase(host)) {
                if (!TextUtils.isEmpty(path) && !"/".equals(path)) return null;
            } else {
                if (!"t.me".equalsIgnoreCase(host) && !"telegram.me".equalsIgnoreCase(host)
                        && !"telegram.dog".equalsIgnoreCase(host)) return null;
                if (!("/" + CHANNEL).equalsIgnoreCase(path) && !("/" + CHANNEL + "/").equalsIgnoreCase(path)) return null;
            }
        } else {
            return null;
        }
        for (String field : uri.getQueryParameterNames()) {
            if (!"s".equals(field) && !("tg".equalsIgnoreCase(scheme) && "domain".equals(field))) return null;
        }
        if (uri.getQueryParameters("s").size() != 1) return null;
        String value = uri.getQueryParameter("s");
        return value != null && value.length() <= 48 ? value : null;
    }

    public static BaseFragment resolve(Uri uri, int account) {
        String value = token(uri);
        if (TextUtils.isEmpty(value) || !org.telegram.messenger.UserConfig.isValidAccount(account)) return null;
        int split = value.indexOf('.');
        String raw = (split < 0 ? value : value.substring(0, split)).toLowerCase(Locale.ROOT);
        String name = normalize(raw);
        int id = 0;
        if (split >= 0) {
            String number = value.substring(split + 1);
            if (!number.matches("[1-9][0-9]{0,8}")) return null;
            id = Integer.parseInt(number);
        }
        if (("emoji".equals(name) && id == 0) || ("general".equals(name) && (id == 16 || id == 1_004))) {
            name = "chats";
            id = ChatsPreferencesActivity.localPremiumEmojisRow;
        }
        if (name.equals("bubbles") && (id == 14 || id == 18 || id == 21 || id >= 24 && id <= 30)) {
            name = "appearance";
        }
        if (raw.equals("messages") || raw.equals("nimarko_messages")) {
            switch (id) {
                case 6 -> name = "profiles";
                case 9 -> { name = "filters"; id = 0; }
                case 10 -> id = 32;
                case 11 -> id = 30;
                case 12 -> id = 31;
                case 13 -> id = 35;
                case 16 -> id = 62;
                case 18 -> id = 53;
            }
        }
        if (name.equals("chats") && (id == 14 || id == 15)) {
            name = "profiles";
            id = id == 14 ? MessagesAndProfilesPreferencesActivity.SETTING_EDITED
                    : MessagesAndProfilesPreferencesActivity.SETTING_FORWARD_DATE;
        }
        if (name.equals("chats") && id == ChatsPreferencesActivity.chatAppearanceRow) {
            name = "bubbles";
            id = 0;
        } else if ((name.equals("appearance") || name.equals("bubbles")) && id == AppearancePreferencesActivity.messagesAndProfilesRow
                || name.equals("chats") && id == ChatsPreferencesActivity.messageAppearanceRow) {
            name = "profiles";
            id = 0;
        } else if (name.equals("profiles") && id == MessagesAndProfilesPreferencesActivity.SETTING_PREMIUM_STATUSES) {
            id = MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_PREMIUM;
        }
        if (id == 0) {
            switch (name) {
                case "main": return new MainPreferencesActivity();
                case "system": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openSystemRow);
                case "notifications": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openNotificationsRow);
                case "connection": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openConnectionRow);
                case "backup": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openBackupRow);
                case "navigation": return AppearancePreferencesActivity.forSetting(AppearancePreferencesActivity.openNavigationRow);
                case "effects": return AppearancePreferencesActivity.forSetting(AppearancePreferencesActivity.openInterfaceRow);
                case "bubbles": return AppearancePreferencesActivity.forSetting(AppearancePreferencesActivity.openChatRow);
                case "avatars": return AppearancePreferencesActivity.forSetting(AppearancePreferencesActivity.openAvatarsRow);
                case "list": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openChatListRow);
                case "input": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openInputRow);
                case "gestures": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openGesturesRow);
                case "playback": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openMediaRow);
                case "reactions": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openReactionsRow);
                case "alerts": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openNotificationsRow);
                case "tools": return ChatsPreferencesActivity.forSetting(ChatsPreferencesActivity.openToolsRow);
            }
        }
        for (Entry entry : entries()) {
            if (entry.itemId != id || !name.equals(key(entry.screen)) || !isAvailable(entry, account)) continue;
            int action = switch (entry.screen) {
                case ACTION_SOURCE -> MainPreferencesActivity.ID_SOURCE_CODE;
                case ACTION_UPDATES -> MainPreferencesActivity.ID_UPDATES;
                case ACTION_RESTART -> MainPreferencesActivity.ID_RESTART;
                default -> 0;
            };
            if (action != 0) return new AboutPreferencesActivity().openAtSetting(action);
            return MainPreferencesActivity.fragmentFor(entry);
        }
        return null;
    }

    private SettingsLinks() {}
}
