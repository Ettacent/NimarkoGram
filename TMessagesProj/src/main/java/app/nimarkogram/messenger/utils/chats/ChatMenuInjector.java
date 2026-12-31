
/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.utils.chats;

import org.telegram.tlgen.*;
import org.telegram.messenger.ApplicationLoader;
import static org.telegram.messenger.LocaleController.getString;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.net.Uri;
import android.text.TextUtils;
import android.util.Base64;
import android.view.ViewGroup;
import android.widget.ScrollView;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionIntroActivity;
import org.telegram.ui.CallLogActivity;
import org.telegram.ui.CameraScanActivity;
import org.telegram.ui.ChannelCreateActivity;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.Components.ChatAttachAlert;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.Gifts.GiftSheet;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.ProxyListActivity;

import java.util.ArrayList;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.LockedChats;

public final class ChatMenuInjector {

    private ChatMenuInjector() {}

    public static final int ADMIN_OPTION_REACTIONS      = ChatActivityHelper.OPTION_FOR_ADMINS_REACTIONS;
    public static final int ADMIN_OPTION_PERMISSIONS    = ChatActivityHelper.OPTION_FOR_ADMINS_PERMISSIONS;
    public static final int ADMIN_OPTION_ADMINISTRATORS = ChatActivityHelper.OPTION_FOR_ADMINS_ADMINISTRATORS;
    public static final int ADMIN_OPTION_MEMBERS        = ChatActivityHelper.OPTION_FOR_ADMINS_MEMBERS;
    public static final int ADMIN_OPTION_BLACKLIST      = ChatActivityHelper.OPTION_FOR_ADMINS_PERMISSIONS;
    public static final int ADMIN_OPTION_STATISTICS     = ChatActivityHelper.OPTION_FOR_ADMINS_STATISTICS;
    public static final int ADMIN_OPTION_RECENT_ACTIONS = ChatActivityHelper.OPTION_FOR_ADMINS_RECENT_ACTIONS;

    public static void injectAttachItem(
            ActionBarMenuItem headerItem,
            ActionBarMenu.LazyItem attachItem,
            ChatActivityEnterView chatActivityEnterView,
            ChatAttachAlert chatAttachAlert,
            Context context,
            Theme.ResourcesProvider resourcesProvider
    ) {
        if (headerItem == null) return;

        headerItem.setOnClickListener(v -> {
            if (chatActivityEnterView != null
                    && chatActivityEnterView.hasText()
                    && TextUtils.isEmpty(chatActivityEnterView.getSlowModeTimer())) {

                if (chatAttachAlert != null) {
                    chatAttachAlert.setEditingMessageObject(0, null);
                }
                if (chatActivityEnterView.getAttachButton() != null) {
                    chatActivityEnterView.getAttachButton().performClick();
                }
            } else {

                headerItem.toggleSubMenu(null, null);
            }
        });
    }

    public static void injectPrivacyShortcuts(
            ActionBarMenuItem headerItem,
            ChatActivity chatActivity,
            TLGen_Chat currentChat,
            TLGen_User currentUser,
            boolean hasEncrypted
    ) {
        if (headerItem == null) return;

        final boolean requireBiometrics = AppConfig.askBiometricsToOpenChat && !hasEncrypted;
        final boolean upgradeGroupVisible = currentChat != null
                && !ChatObject.isChannel(currentChat) && currentChat.creator;

        if (!requireBiometrics && !upgradeGroupVisible) return;

        if (requireBiometrics) {

            final long dialogId = currentUser != null ? currentUser.id
                    : (currentChat != null ? -currentChat.id : 0L);
            if (dialogId != 0L && LockedChats.isLocked(chatActivity.getCurrentAccount(), dialogId)) {
                headerItem.lazilyAddSubItem(
                        ChatActivityHelper.OPTION_DO_NOT_ASK_PASSCODE,
                        R.drawable.msg_secret,
                        getString(R.string.NM_CH_DoNotAskPasscode));
            } else {
                headerItem.lazilyAddSubItem(
                        ChatActivityHelper.OPTION_ASK_PASSCODE,
                        R.drawable.msg_secret,
                        getString(R.string.NM_CH_AskPasscode));
            }
        }

        if (upgradeGroupVisible) {
            headerItem.lazilyAddSubItem(
                    ChatActivityHelper.OPTION_UPGRADE_GROUP,
                    R.drawable.ic_upward_solar,
                    getString(R.string.NM_CH_UpgradeGroup));
        }
    }

    public static final class HeaderActions {
        private record Action(int id, int icon, CharSequence title) {}
        private final ArrayList<Action> actions = new ArrayList<>();
        private ActionBarMenuItem.Item item;
        private long adminChatId;

        private boolean available(ChatActivity chat, Action action) {
            return adminChatId == 0 || ChatActivityHelper.getInstance(chat.getCurrentAccount())
                    .currentAdminChat(chat, adminChatId, action.id()) != null;
        }

        public void add(int id, int icon, CharSequence title) {
            actions.add(new Action(id, icon, title));
        }

        public ActionBarMenuItem.Item attach(ActionBarMenuItem header, ChatActivity chat, int icon, String title) {
            if (actions.isEmpty()) return null;
            return item = header.lazilyAddSwipeBackItem(icon, null, title, () -> {
                ItemOptions page = createHeaderSubmenu(header, chat);
                ArrayList<android.view.View> rows = new ArrayList<>();
                for (Action action : actions) {
                    addHeaderAction(page, header, chat, action.id(), action.icon(), action.title());
                    rows.add(page.getLastView());
                }
                ScrollView content = headerSubmenuContent(page, header);
                if (adminChatId != 0) {
                    content.addOnAttachStateChangeListener(new android.view.View.OnAttachStateChangeListener() {
                        @Override
                        public void onViewAttachedToWindow(android.view.View view) {
                            boolean any = false;
                            for (int i = 0; i < rows.size(); i++) {
                                boolean visible = available(chat, actions.get(i));
                                rows.get(i).setVisibility(visible ? android.view.View.VISIBLE : android.view.View.GONE);
                                any |= visible;
                            }
                            if (item != null) item.setVisibility(any ? android.view.View.VISIBLE : android.view.View.GONE);
                        }

                        @Override
                        public void onViewDetachedFromWindow(android.view.View view) {
                            if (item != null) item.setVisibility(android.view.View.VISIBLE);
                        }
                    });
                }
                return content;
            });
        }

        public boolean addToSidebar(ItemOptions parent, ActionBarMenuSubItem source, ChatActivity chat) {
            if (item == null || item.getView() != source) return false;
            ItemOptions page = parent.makeSwipeback();
            page.add(R.drawable.msg_arrow_back, getString(R.string.Back), parent::closeSwipeback);
            page.addGap();
            boolean any = false;
            for (Action action : actions) {
                if (!available(chat, action)) continue;
                any = true;
                page.add(action.icon(), action.title(),
                        () -> chat.getActionBar().getActionBarMenuOnItemClick().onItemClick(action.id()));
            }
            if (!any) return true;
            parent.add(source.getIconResId(), source.getTextView().getText(), () -> {
                page.setOnDismiss(parent::dismiss);
                parent.openSwipeback(page);
            });
            return true;
        }
    }

    public static ItemOptions createHeaderSubmenu(ActionBarMenuItem headerItem, ChatActivity chatActivity) {
        ItemOptions options = ItemOptions.swipeback(headerItem.getPopupLayout(), chatActivity.getResourceProvider());
        options.add(R.drawable.msg_arrow_back, getString(R.string.Back), () -> {
            if (headerItem.getPopupLayout() != null && headerItem.getPopupLayout().getSwipeBack() != null) {
                headerItem.getPopupLayout().getSwipeBack().closeForeground();
            }
        });
        options.addGap();
        return options;
    }
    public static void addHeaderAction(ItemOptions options, ActionBarMenuItem headerItem,
                                       ChatActivity chatActivity, int id, int icon, CharSequence title) {
        options.add(icon, title, () -> {
            headerItem.closeSubMenu();
            chatActivity.getActionBar().getActionBarMenuOnItemClick().onItemClick(id);
        });
    }
    public static ActionBarMenuItem.Item attachHeaderSubmenu(ItemOptions options, ActionBarMenuItem headerItem, int icon, String title) {
        if (options.getLinearLayout().getChildCount() <= 2) return null;
        return headerItem.lazilyAddSwipeBackItem(icon, null, title, headerSubmenuContent(options, headerItem));
    }

    private static ScrollView headerSubmenuContent(ItemOptions options, ActionBarMenuItem headerItem) {
        ScrollView content = new ScrollView(headerItem.getContext());
        content.setVerticalScrollBarEnabled(false);
        content.addView(options.getLinearLayout(), new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return content;
    }
    public static void injectAdminShortcuts(ActionBarMenuItem headerItem, ChatActivity chatActivity, TLGen_Chat currentChat) {
        attachAdminShortcuts(headerItem, chatActivity, currentChat);
    }

    static boolean canOpenAdminAction(int id, TLGen_Chat chat) {
        if (ChatObject.isNotInChat(chat) || !ChatObject.hasAdminRights(chat)) return false;
        return switch (id) {
            case ADMIN_OPTION_REACTIONS -> AppConfig.adminsReactions && ChatObject.canChangeChatInfo(chat);
            case ADMIN_OPTION_PERMISSIONS -> AppConfig.adminsPermissions;
            case ADMIN_OPTION_ADMINISTRATORS -> AppConfig.adminsAdministrators;
            case ADMIN_OPTION_MEMBERS -> AppConfig.adminsMembers;
            case ADMIN_OPTION_STATISTICS -> AppConfig.adminsStatistics && ChatObject.isBoostSupported(chat);
            case ADMIN_OPTION_RECENT_ACTIONS -> AppConfig.adminsRecentActions && ChatObject.isChannel(chat);
            default -> false;
        };
    }

    public static HeaderActions attachAdminShortcuts(ActionBarMenuItem headerItem, ChatActivity chatActivity, TLGen_Chat currentChat) {
        if (headerItem == null || currentChat == null) return null;
        HeaderActions options = new HeaderActions();
        options.adminChatId = currentChat.id;

        if (canOpenAdminAction(ADMIN_OPTION_REACTIONS, currentChat)) {
            options.add(ADMIN_OPTION_REACTIONS, R.drawable.msg_reactions2, getString(R.string.Reactions));
        }

        if (canOpenAdminAction(ADMIN_OPTION_PERMISSIONS, currentChat)
                && !(ChatObject.isChannel(currentChat) && !currentChat.megagroup)
                && !currentChat.gigagroup) {
            options.add(ADMIN_OPTION_PERMISSIONS, R.drawable.msg_permissions, getString(R.string.ChannelPermissions));
        }
        if (canOpenAdminAction(ADMIN_OPTION_ADMINISTRATORS, currentChat)) {
            options.add(ADMIN_OPTION_ADMINISTRATORS, R.drawable.msg_admins, getString(R.string.ChannelAdministrators));
        }
        if (canOpenAdminAction(ADMIN_OPTION_MEMBERS, currentChat)) {
            options.add(ADMIN_OPTION_MEMBERS, R.drawable.msg_groups, getString(R.string.ChannelMembers));
        }
        if (canOpenAdminAction(ADMIN_OPTION_PERMISSIONS, currentChat)
                && ((ChatObject.isChannel(currentChat) && !currentChat.megagroup) || currentChat.gigagroup)) {
            options.add(ADMIN_OPTION_BLACKLIST, R.drawable.msg_user_remove, getString(R.string.ChannelBlacklist));
        }
        if (canOpenAdminAction(ADMIN_OPTION_STATISTICS, currentChat)) {
            options.add(ADMIN_OPTION_STATISTICS, R.drawable.msg_stats, getString(R.string.StatisticsAndBoosts));
        }
        if (canOpenAdminAction(ADMIN_OPTION_RECENT_ACTIONS, currentChat)) {
            options.add(ADMIN_OPTION_RECENT_ACTIONS, R.drawable.msg_log, getString(R.string.EventLog));
        }
        if (options.actions.isEmpty()) return null;
        options.attach(headerItem, chatActivity, R.drawable.msg_admins, getString(R.string.NM_Menu_Manage));
        return options;
    }

    public static void injectCreateChannel(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        io.add(R.drawable.msg_channel, getString(R.string.NewChannel), () -> {
            SharedPreferences prefs = fragment.getMessagesController().getMainSettings();
            if (!BuildVars.DEBUG_VERSION && prefs.getBoolean("channel_intro", false)) {
                Bundle args = new Bundle();
                args.putInt("step", 0);
                fragment.presentFragment(new ChannelCreateActivity(args));
            } else {
                fragment.presentFragment(new ActionIntroActivity(ActionIntroActivity.ACTION_TYPE_CHANNEL_CREATE));
                prefs.edit().putBoolean("channel_intro", true).apply();
            }
        });
    }

    public static void injectArchived(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        io.addIf(!AppConfig.hideArchiveFromChatsList, R.drawable.msg_archive,
                getString(R.string.ArchivedChats),
                () -> openArchivedChats(fragment));
    }

    public static void injectCalls(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        io.add(R.drawable.msg_calls, getString(R.string.Calls), () -> {
            Bundle args = new Bundle();
            args.putBoolean("needFinishFragment", false);
            args.putBoolean("hasMainTabs", false);
            fragment.presentFragment(new CallLogActivity(args));
        });
    }

    public static void injectGifts(ItemOptions io, int currentAccount, Context context) {
        if (io == null || context == null) return;
        final MessagesController mc = MessagesController.getInstance(currentAccount);
        final boolean available = mc != null && mc.config.starsGiftsEnabled.get() && !mc.premiumFeaturesBlocked();
        if (!available) return;
        io.addGap();
        io.add(R.drawable.menu_gift, getString(R.string.Gift2TitleSelf1), () -> {
            AndroidUtilities.runOnUIThread(() -> {
                GiftSheet alert = new GiftSheet(context, currentAccount,
                        UserConfig.getInstance(currentAccount).getClientUserId(),
                        null, null);
                alert.show();
            });
        });
    }

    public static void injectScanQR(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        io.add(R.drawable.msg_qrcode, getString(R.string.AuthAnotherClient), () -> {
            Activity activity = fragment.getParentActivity();
            if (activity == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && activity.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                activity.requestPermissions(
                        new String[]{Manifest.permission.CAMERA},
                        ActionIntroActivity.CAMERA_PERMISSION_REQUEST_CODE
                );
                return;
            }

            if (activity instanceof LaunchActivity) {
                LaunchActivity launch = (LaunchActivity) activity;
                openCameraScanActivity(fragment, launch.actionBarLayout, fragment.getCurrentAccount());

                if (AndroidUtilities.isTablet()
                        && launch.actionBarLayout != null
                        && launch.rightActionBarLayout != null) {
                    launch.actionBarLayout.rebuildFragments(INavigationLayout.REBUILD_FLAG_REBUILD_LAST);
                    launch.rightActionBarLayout.rebuildFragments(INavigationLayout.REBUILD_FLAG_REBUILD_LAST);
                }
            }
        });
    }

    public static void injectProxySettings(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        boolean available = false;
        for (int i = 0; i < UserConfig.MAX_ACCOUNT_COUNT; i++) {
            UserConfig userConfig = AccountInstance.getInstance(i).getUserConfig();
            if (userConfig == null) continue;
            TLGen_User user = userConfig.getCurrentUser();
            if (user == null || TextUtils.isEmpty(user.phone)) continue;
            String phone = user.phone;
            if (phone.startsWith("7") || phone.startsWith("98") || phone.startsWith("964")) {
                available = true;
                break;
            }
        }

        if (available) {
            int state = ConnectionsManager.getInstance(fragment.getCurrentAccount()).getConnectionState();
            boolean connected = state == ConnectionsManager.ConnectionStateConnected
                    || state == ConnectionsManager.ConnectionStateUpdating;
            SharedPreferences prefs = ApplicationLoader.applicationContext
                    .getSharedPreferences("mainconfig", Context.MODE_PRIVATE);
            boolean proxyEnabled = prefs.getBoolean("proxy_enabled", false);
            if (proxyEnabled && connected) available = false;
        }
        io.addGapIf(available);
        io.addIf(available, R.drawable.shield_network_filled_solar, getString(R.string.ProxySettings),
                () -> fragment.presentFragment(new ProxyListActivity()));
    }

    private static void openCameraScanActivity(BaseFragment fragment, INavigationLayout actionBarLayout, int account) {
        CameraScanActivity.showAsSheet(fragment, false, CameraScanActivity.TYPE_QR_LOGIN,
                new CameraScanActivity.CameraScanActivityDelegate() {
                    @Override
                    public boolean processQr(String link, Runnable onLoadEnd) {
                        AndroidUtilities.runOnUIThread(() -> {
                            try {
                                Uri uri = Uri.parse(link);
                                if (!"tg".equalsIgnoreCase(uri.getScheme())
                                        || !"login".equalsIgnoreCase(uri.getHost())) {
                                    throw new IllegalArgumentException("Not a Telegram login QR");
                                }
                                String code = uri.getQueryParameter("token");
                                if (TextUtils.isEmpty(code)) throw new IllegalArgumentException("Missing login token");
                                byte[] token = Base64.decode(code, Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
                                if (token.length == 0 || token.length > 256) throw new IllegalArgumentException("Invalid login token");

                                TLMethod_auth_acceptLoginToken req = new TLMethod_auth_acceptLoginToken();
                                req.token = token;
                                ConnectionsManager.getInstance(account).sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
                                    if (err != null && actionBarLayout != null) {
                                        List<BaseFragment> stack = actionBarLayout.getFragmentStack();
                                        if (stack != null && !stack.isEmpty()) {
                                            AlertsCreator.showSimpleAlert(stack.get(stack.size() - 1),
                                                    getString(R.string.AuthAnotherClient), err.text);
                                        }
                                    }
                                    if (onLoadEnd != null) onLoadEnd.run();
                                }));
                            } catch (Exception e) {
                                FileLog.e("Failed to pass qr code auth", e);
                                if (actionBarLayout != null) {
                                    List<BaseFragment> stack = actionBarLayout.getFragmentStack();
                                    if (stack != null && !stack.isEmpty()) {
                                        BaseFragment fr = stack.get(0);
                                        AndroidUtilities.runOnUIThread(() ->
                                                AlertsCreator.showSimpleAlert(fr,
                                                        getString(R.string.AuthAnotherClient),
                                                        getString(R.string.ErrorOccurred)));
                                    }
                                }
                                if (onLoadEnd != null) onLoadEnd.run();
                            }
                        }, 750);
                        return true;
                    }
                });
    }

    public static void openArchivedChats(BaseFragment fragment) {
        if (fragment == null) return;
        Bundle args = new Bundle();
        args.putInt("folderId", 1);
        fragment.presentFragment(new DialogsActivity(args));
    }

    public static void injectCallShortcuts(
            ActionBarMenuItem headerItem,
            TLGen_UserFull userFull,
            int callActionId,
            int videoCallActionId
    ) {
        if (headerItem == null || userFull == null) return;
        if (!userFull.phone_calls_available) return;
        headerItem.lazilyAddSubItem(callActionId, R.drawable.msg_callback, getString(R.string.Call));
        if (userFull.video_calls_available) {
            headerItem.lazilyAddSubItem(videoCallActionId, R.drawable.msg_videocall, getString(R.string.VideoCall));
        }
    }

    public static void injectSaved(ItemOptions io, BaseFragment fragment) {
        if (io == null || fragment == null) return;
        io.addIf(
                !AppConfig.showMainTabs,
                R.drawable.msg_saved,
                getString(R.string.SavedMessages),
                () -> fragment.presentFragment(ChatActivity.of(ChatHelper2.getCustomChatID(fragment.getCurrentAccount())))
        );
    }
}
