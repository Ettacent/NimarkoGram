/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import static app.nimarkogram.messenger.preferences.SettingsSearchIndex.*;

import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.UItem;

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
                case GeneralPreferencesActivity.openContentRow -> "emoji";
                case GeneralPreferencesActivity.openBackupRow -> "backup";
                default -> null;
            };
        }
        if (owner instanceof AppearancePreferencesActivity) {
            return switch (itemId) {
                case AppearancePreferencesActivity.openNavigationRow -> "navigation";
                case AppearancePreferencesActivity.openInterfaceRow -> "effects";
                case AppearancePreferencesActivity.openChatRow -> "bubbles";
                case AppearancePreferencesActivity.openAvatarsRow -> "avatars";
                default -> null;
            };
        }
        if (owner instanceof ChatsPreferencesActivity) {
            return switch (itemId) {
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

    static String url(BaseFragment owner, UItem item) {
        if (item == null) return null;
        String alias = item.getLinkAlias();
        if (!TextUtils.isEmpty(alias) && alias.startsWith("nimarko_")) {
            return CHANNEL_URL + "?s=" + normalize(alias);
        }
        String group = section(owner, item.id);
        if (group != null) return CHANNEL_URL + "?s=" + group;
        Entry entry = indexedRow(owner, item);
        if (entry == null || entry.itemId <= 0 || !isAvailable(entry, owner.getCurrentAccount())) return null;
        String name = key(entry.screen);
        return name == null ? null : CHANNEL_URL + "?s=" + name + "." + entry.itemId;
    }

    static boolean share(BaseFragment owner, UItem item, View view) {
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
        String name = normalize(split < 0 ? value : value.substring(0, split));
        int id = 0;
        if (split >= 0) {
            String number = value.substring(split + 1);
            if (!number.matches("[1-9][0-9]{0,8}")) return null;
            id = Integer.parseInt(number);
        }
        if (id == 0) {
            switch (name) {
                case "main": return new MainPreferencesActivity();
                case "system": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openSystemRow);
                case "notifications": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openNotificationsRow);
                case "connection": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openConnectionRow);
                case "emoji": return GeneralPreferencesActivity.forSetting(GeneralPreferencesActivity.openContentRow);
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
