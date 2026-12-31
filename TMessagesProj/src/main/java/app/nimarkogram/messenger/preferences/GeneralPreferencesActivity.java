/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import org.telegram.tlgen.*;
import android.content.res.AssetFileDescriptor;
import app.nimarkogram.messenger.notifications.InAppNotifications;
import java.io.IOException;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationsService;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stars;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Reactions.ReactionsLayoutInBubble;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.SelectAnimatedEmojiDialog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ConfigBackup;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;

public class GeneralPreferencesActivity extends UniversalPreferencesActivity {

    @Override
    public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        org.telegram.ui.Components.AnimatedLinearLayout panel = super.getInAppNotificationPanel();
        int verticalPadding = AndroidUtilities.dp(7);
        if (panel != null && (panel.getPaddingTop() != verticalPadding || panel.getPaddingBottom() != 0)) {
            panel.setPadding(panel.getPaddingLeft(), verticalPadding, panel.getPaddingRight(), 0);
        }
        return panel;
    }

    private static final int PAGE_OVERVIEW = 0;
    private static final int PAGE_SYSTEM = 1;
    private static final int PAGE_NOTIFICATIONS = 2;
    private static final int PAGE_CONNECTION = 3;
    private static final int PAGE_BACKUP = 5;

    static final int openSystemRow = 1_001;
    static final int openNotificationsRow = 1_002;
    static final int openConnectionRow = 1_003;
    static final int openBackupRow = 1_005;

    private final int page;

    private static final int MAX_CONFIG_IMPORT_BYTES = 2 * 1024 * 1024;

    private static final int springAnimationRow = 1;
    private static final int predictiveBackRow = 3;

    private static final int silenceNonContactsRow = 4;
    private static final int residentNotificationRow = 6;
    private static final int notificationReactionsRow = 17;
    private static final int notificationReactionEmojiRow = 18;

    private static final int exportConfigRow = 19;
    private static final int importConfigRow = 20;
    private static final int inAppNotificationsRow = 21;
    private static final int inAppNotificationsPreviewRow = 22;

    private static final int hideStoriesRow = 7;
    private static final int archiveStoriesRow = 8;

    private static final int useSystemEmojiRow = 9;
    private static final int tabledModeRow = 11;

    private static final int downloadSpeedBoostRow = 12;
    private static final int uploadSpeedBoostRow = 13;
    private static final int slowNetworkMode = 14;


    private volatile boolean uiAlive;
    private volatile int uiGeneration;
    private Runnable premiumBulletinRunnable;

    public GeneralPreferencesActivity() {
        this(PAGE_OVERVIEW);
    }

    private GeneralPreferencesActivity(int page) {
        this.page = page;
    }

    public static String notificationSearchTerms() {
        return getString(R.string.NM_InAppNotifications) + " " + getString(R.string.InAppNotifications)
                + " " + getString(R.string.NM_InAppNotifications_SearchTerms);
    }

    public static UniversalPreferencesActivity forInAppNotifications() {
        return forSetting(inAppNotificationsRow).openAtSetting(inAppNotificationsRow);
    }

    public static GeneralPreferencesActivity forSetting(int itemId) {
        int targetPage = switch (itemId) {
            case openSystemRow -> PAGE_SYSTEM;
            case openNotificationsRow -> PAGE_NOTIFICATIONS;
            case openConnectionRow -> PAGE_CONNECTION;
            case openBackupRow -> PAGE_BACKUP;
            case springAnimationRow, predictiveBackRow,
                    useSystemEmojiRow, tabledModeRow -> PAGE_SYSTEM;
            case silenceNonContactsRow, residentNotificationRow, notificationReactionsRow,
                    notificationReactionEmojiRow, hideStoriesRow, archiveStoriesRow,
                    inAppNotificationsRow, inAppNotificationsPreviewRow -> PAGE_NOTIFICATIONS;
            case downloadSpeedBoostRow, uploadSpeedBoostRow, slowNetworkMode -> PAGE_CONNECTION;
            case exportConfigRow, importConfigRow -> PAGE_BACKUP;
            default -> PAGE_OVERVIEW;
        };
        return new GeneralPreferencesActivity(targetPage);
    }

    @Override
    public boolean onFragmentCreate() {
        configRequest = null;
        uiAlive = true;
        uiGeneration++;
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        configRequest = null;
        uiAlive = false;
        uiGeneration++;
        if (premiumBulletinRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(premiumBulletinRunnable);
            premiumBulletinRunnable = null;
        }
        if (selectReactionDialog != null) {
            try {
                selectReactionDialog.dismiss();
            } catch (Throwable ignored) {
            }
            selectReactionDialog = null;
        }
        super.onFragmentDestroy();
    }

    @Override
    protected CharSequence getTitle() {
        return switch (page) {
            case PAGE_SYSTEM -> getString(R.string.NM_SettingsSectionSystemAnimations);
            case PAGE_NOTIFICATIONS -> getString(R.string.NM_SettingsSectionNotificationsStories);
            case PAGE_CONNECTION -> getString(R.string.NM_SettingsSectionConnection);
            case PAGE_BACKUP -> getString(R.string.NM_SettingsSectionDataBackup);
            default -> getString(R.string.NM_Cat_General);
        };
    }

    @Override
    public View createView(Context context) {
        setMD3(true);
        return super.createView(context);
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        switch (page) {
            case PAGE_SYSTEM -> {
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionSystemAnimations)));
                fillInterface(items);
                items.add(UItem.asShadow(getString(R.string.NM_PV_System)));
            }
            case PAGE_NOTIFICATIONS -> {
                fillNotifications(items);
                items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryNotificationsStories)));
            }
            case PAGE_CONNECTION -> {
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionConnection)));
                fillConnection(items);
                items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryConnection)));
            }
            case PAGE_BACKUP -> {
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionDataBackup)));
                fillData(items);
            }
            default -> fillOverview(items);
        }
    }

    private void fillOverview(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionInterface)));
        items.add(asSettingsLink(openSystemRow, IconBackgroundColors.BLUE,
                R.drawable.msg_speed, getString(R.string.NM_SettingsSectionSystemAnimations),
                getString(R.string.NM_PV_System)));
        items.add(asSettingsLink(openNotificationsRow, IconBackgroundColors.PURPLE,
                R.drawable.msg_notifications, getString(R.string.NM_SettingsSectionNotificationsStories),
                getString(R.string.NM_SettingsSummaryNotificationsStories)));
        items.add(asSettingsLink(openConnectionRow, IconBackgroundColors.CYAN,
                R.drawable.msg_satellite, getString(R.string.NM_SettingsSectionConnection),
                getString(R.string.NM_SettingsSummaryConnection)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionDataContent)));
        items.add(asSettingsLink(openBackupRow, IconBackgroundColors.GREEN,
                R.drawable.files_storage, getString(R.string.NM_SettingsSectionDataBackup),
                getString(R.string.NM_SettingsSummaryDataBackup)));
        items.add(UItem.asShadow(null));
    }

    static void notifyStoriesVisibilityChanged(boolean posting) {
        for (int account = 0; account < UserConfig.MAX_ACCOUNT_COUNT; account++) {
            if (!UserConfig.getInstance(account).isClientActivated()) continue;
            NotificationCenter center = NotificationCenter.getInstance(account);
            center.postNotificationName(NotificationCenter.storiesUpdated);
            if (posting) center.postNotificationName(NotificationCenter.storiesEnabledUpdate);
        }
    }

    private void fillInterface(ArrayList<UItem> items) {
        items.add(asSettingsValue(springAnimationRow, IconBackgroundColors.BLUE,
                R.drawable.msg_speed, getString(R.string.EP_NavigationAnimation), getSpringValue()));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            items.add(SettingsHelper.asSwitchCG(predictiveBackRow, getString(R.string.NM_PredictiveBackAnimation))
                    .setChecked(AppConfig.predictiveBack)
            );
        }
        items.add(SettingsHelper.asSwitchCG(useSystemEmojiRow, getString(R.string.AP_SystemEmoji))
                .setChecked(AppConfig.systemEmoji)
        );
        items.add(asSettingsValue(tabledModeRow, IconBackgroundColors.CYAN,
                R.drawable.msg_screencast_off, getString(R.string.AP_Tablet_Mode), getTabletModeValue()));
    }

    private void fillNotifications(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.NM_NoticesGroup)));
        items.add(SettingsHelper.asSwitchCG(inAppNotificationsRow,
                getString(R.string.NM_InAppNotifications), getString(R.string.NM_InAppNotificationsDesc))
                .setChecked(AppConfig.inAppNotifications));
        if (AppConfig.inAppNotifications) {
            items.add(asSettingsLink(inAppNotificationsPreviewRow, IconBackgroundColors.BLUE,
                    R.drawable.msg_played, getString(R.string.NM_InAppNotificationsPreview),
                    getString(R.string.NM_SettingsPreviewAlert)));
        }
        items.add(UItem.asShadow(-101, null));
        items.add(UItem.asHeader(-102, getString(R.string.Notifications)));
        items.add(SettingsHelper.asSwitchCG(silenceNonContactsRow,
                        getString(R.string.NM_SilenceNonContacts),
                        getString(R.string.NM_SilenceNonContacts_Desc))
                .setChecked(AppConfig.silenceNonContacts)
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            items.add(SettingsHelper.asSwitchCG(residentNotificationRow, getString(R.string.NM_ResidentNotification))
                    .setChecked(AppConfig.residentNotification)
            );
        }
        items.add(SettingsHelper.asSwitchCG(notificationReactionsRow,
                        getString(R.string.NM_NotificationReactions),
                        getString(R.string.NM_NotificationReactions_Desc))
                .setChecked(AppConfig.notificationReactions)
        );
        if (AppConfig.notificationReactions) {
            if (notificationReactionCell == null) {
                notificationReactionCell = new NotificationReactionCell(getContext());
            }
            notificationReactionCell.update(false);
            items.add(UItem.asCustom(notificationReactionEmojiRow, notificationReactionCell));
        }
        items.add(UItem.asShadow(-103, null));
        items.add(UItem.asHeader(-104, getString(R.string.NM_StoriesGroup)));
        items.add(SettingsHelper.asSwitchCG(hideStoriesRow,
                        getString(R.string.NM_HideStories),
                        getString(R.string.NM_HideStories_Desc))
                .setChecked(AppConfig.hideStories)
        );
        items.add(asSettingsLink(archiveStoriesRow, IconBackgroundColors.ORANGE,
                R.drawable.msg_archive_stories, getString(R.string.NM_ArchiveStories),
                getString(R.string.NM_ArchiveStories_Desc)));
    }

    private void fillConnection(ArrayList<UItem> items) {
        items.add(asSettingsValue(downloadSpeedBoostRow, IconBackgroundColors.BLUE_DEEP,
                R.drawable.msg_filled_data_received,
                getString(R.string.EP_DownloadSpeedBoost), getDownloadSpeedBoostText()));
        items.add(SettingsHelper.asSwitchCG(uploadSpeedBoostRow, getString(R.string.NM_GE_UploadSpeedBoost))
                .setChecked(AppConfig.uploadSpeedBoost)
        );
        items.add(SettingsHelper.asSwitchCG(slowNetworkMode, getString(R.string.EP_SlowNetworkMode))
                .setChecked(AppConfig.slowNetworkMode)
        );
    }

    private void fillData(ArrayList<UItem> items) {
        items.add(asSettingsLink(exportConfigRow, IconBackgroundColors.ORANGE,
                R.drawable.msg_share, getString(R.string.NM_Config_Export),
                getString(R.string.NM_Config_Export_Desc)));
        items.add(asSettingsLink(importConfigRow, IconBackgroundColors.GREEN,
                R.drawable.msg_download, getString(R.string.NM_Config_Import),
                getString(R.string.NM_Config_Import_Desc)));
        items.add(UItem.asShadow(getString(R.string.NM_Config_Info)));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == openSystemRow) {
            presentFragment(new GeneralPreferencesActivity(PAGE_SYSTEM));
        } else if (item.id == openNotificationsRow) {
            presentFragment(new GeneralPreferencesActivity(PAGE_NOTIFICATIONS));
        } else if (item.id == openConnectionRow) {
            presentFragment(new GeneralPreferencesActivity(PAGE_CONNECTION));
        } else if (item.id == openBackupRow) {
            presentFragment(new GeneralPreferencesActivity(PAGE_BACKUP));
        } else if (item.id == springAnimationRow) {
            ArrayList<String> configStringKeys = new ArrayList<>();
            ArrayList<Integer> configValues = new ArrayList<>();

            configStringKeys.add(getString(R.string.EP_NavigationAnimationSpring));
            configValues.add(AppConfig.SPRING_SPRING);

            configStringKeys.add(getString(R.string.EP_NavigationAnimationBezier));
            configValues.add(AppConfig.SPRING_CLASSIC);

            configStringKeys.add(getString(R.string.NimarkoNavigationAnimationMaterial));
            configValues.add(AppConfig.SPRING_MATERIAL);

            PopupHelper.show(configStringKeys, getString(R.string.EP_NavigationAnimation), configValues.indexOf(AppConfig.springAnimation), getContext(), i -> {
                AppConfig.setSpringAnimation(configValues.get(i));
                updateItemsAfterToggle();
            });
        } else if (item.id == predictiveBackRow) {
            AppConfig.togglePredictiveBack();
            SettingsHelper.updateCheckState(item, view, AppConfig.predictiveBack);
            if (getParentActivity() instanceof LaunchActivity launch) launch.refreshPredictiveBack();
        } else if (item.id == inAppNotificationsRow) {
            AppConfig.toggleInAppNotifications();
            SettingsHelper.updateCheckState(item, view, AppConfig.inAppNotifications);
            InAppNotifications.dismiss();
            updateItemsAfterToggle();
        } else if (item.id == inAppNotificationsPreviewRow) {
            InAppNotifications.preview();
        } else if (item.id == silenceNonContactsRow) {
            AppConfig.toggleSilenceNonContacts();
            SettingsHelper.updateCheckState(item, view, AppConfig.silenceNonContacts);
        } else if (item.id == residentNotificationRow) {
            AppConfig.toggleResidentNotification();
            SettingsHelper.updateCheckState(item, view, AppConfig.residentNotification);

            ApplicationLoader.applicationContext.stopService(new Intent(ApplicationLoader.applicationContext, NotificationsService.class));
            ApplicationLoader.startPushService();
        } else if (item.id == notificationReactionsRow) {
            AppConfig.toggleNotificationReactions();
            SettingsHelper.updateCheckState(item, view, AppConfig.notificationReactions);

            updateItemsAfterToggle();
        } else if (item.id == notificationReactionEmojiRow) {
            showNotificationReactionDialog(view);
        } else if (item.id == hideStoriesRow) {
            AppConfig.toggleHideStories();
            SettingsHelper.updateCheckState(item, view, AppConfig.hideStories);

            notifyStoriesVisibilityChanged(true);
        } else if (item.id == archiveStoriesRow) {
            showStoriesArchiveConfigurator();
        } else if (item.id == useSystemEmojiRow) {
            AppConfig.toggleSystemEmoji();
            SettingsHelper.updateCheckState(item, view, AppConfig.systemEmoji);


            showRestartBulletin();
        } else if (item.id == tabledModeRow) {
            showTabletModeSelector(() -> {
                updateItemsAfterToggle();

                AndroidUtilities.resetTabletFlag();
                if (getParentActivity() instanceof LaunchActivity launchActivity) {
                    launchActivity.invalidateTabletMode();
                }
            });
        } else if (item.id == downloadSpeedBoostRow) {
            ArrayList<String> configStringKeys = new ArrayList<>();
            ArrayList<Integer> configValues = new ArrayList<>();

            configStringKeys.add(getString(R.string.LiteBatteryDisabled));
            configValues.add(AppConfig.DL_BOOST_NONE);

            configStringKeys.add(getString(R.string.LiteBatteryEnabled));
            configValues.add(AppConfig.DL_BOOST_AVERAGE);

            configStringKeys.add(getString(R.string.EP_DownloadSpeedBoostExtreme));
            configValues.add(AppConfig.DL_BOOST_EXTREME);

            PopupHelper.show(configStringKeys, getString(R.string.EP_DownloadSpeedBoost), configValues.indexOf(AppConfig.downloadSpeedBoost), getContext(), i -> {
                AppConfig.setDownloadSpeedBoost(configValues.get(i));
                updateItemsAfterToggle();
            });
        } else if (item.id == uploadSpeedBoostRow) {
            AppConfig.toggleUploadSpeedBoost();
            SettingsHelper.updateCheckState(item, view, AppConfig.uploadSpeedBoost);
        } else if (item.id == slowNetworkMode) {
            AppConfig.toggleSlowNetworkMode();
            SettingsHelper.updateCheckState(item, view, AppConfig.slowNetworkMode);

            ApplicationLoader.refreshConnectionPolicy();
        } else if (item.id == exportConfigRow) {
            exportConfig();
        } else if (item.id == importConfigRow) {
            importConfig();
        }
    }

    @Override
    public boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return SettingsLinks.share(this, item, view);
    }

    private String getSpringValue()  {
        return switch (AppConfig.springAnimation) {
            case AppConfig.SPRING_CLASSIC -> getString(R.string.EP_NavigationAnimationBezier);
            case AppConfig.SPRING_MATERIAL -> getString(R.string.NimarkoNavigationAnimationMaterial);
            default -> getString(R.string.EP_NavigationAnimationSpring);
        };
    }

    private String getDownloadSpeedBoostText()  {
        return switch (AppConfig.downloadSpeedBoost) {
            case AppConfig.DL_BOOST_NONE -> getString(R.string.LiteBatteryDisabled);
            case AppConfig.DL_BOOST_AVERAGE -> getString(R.string.LiteBatteryEnabled);
            case AppConfig.DL_BOOST_EXTREME -> getString(R.string.EP_DownloadSpeedBoostExtreme);
            default -> getString(R.string.LiteBatteryDisabled);
        };
    }

    private void showTabletModeSelector(Runnable runnable) {
        ArrayList<String> configStringKeys = new ArrayList<>();
        ArrayList<Integer> configValues = new ArrayList<>();

        configStringKeys.add(getString(R.string.QualityAuto));
        configValues.add(AppConfig.TABLET_AUTO);

        configStringKeys.add(getString(R.string.LiteBatteryEnabled));
        configValues.add(AppConfig.TABLET_ENABLE);

        configStringKeys.add(getString(R.string.LiteBatteryDisabled));
        configValues.add(AppConfig.TABLET_DISABLE);

        PopupHelper.show(configStringKeys, getString(R.string.AP_Tablet_Mode), configValues.indexOf(AppConfig.tabletMode), getContext(), i -> {
            AppConfig.setTabletMode(configValues.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private String getTabletModeValue()  {
        return switch (AppConfig.tabletMode) {
            case AppConfig.TABLET_ENABLE -> getString(R.string.LiteBatteryEnabled);
            case AppConfig.TABLET_DISABLE -> getString(R.string.LiteBatteryDisabled);
            default -> getString(R.string.QualityAuto);
        };
    }

    private void showStoriesArchiveConfigurator() {
        ArrayList<String> prefTitle = new ArrayList<>();
        ArrayList<Integer> prefIcon = new ArrayList<>();
        ArrayList<Boolean> prefCheck = new ArrayList<>();
        ArrayList<Boolean> prefDivider = new ArrayList<>();
        ArrayList<Runnable> clickListener = new ArrayList<>();

        prefTitle.add(getString(R.string.FilterContacts));
        prefIcon.add(R.drawable.msg_contacts);
        prefCheck.add(AppConfig.archiveStoriesFromUsers);
        prefDivider.add(false);
        clickListener.add(AppConfig::toggleArchiveStoriesFromUsers);

        prefTitle.add(getString(R.string.FilterChannels));
        prefIcon.add(R.drawable.msg_channel);
        prefCheck.add(AppConfig.archiveStoriesFromChannels);
        prefDivider.add(false);
        clickListener.add(AppConfig::toggleArchiveStoriesFromChannels);

        PopupHelper.showSwitchAlert(
                getString(R.string.NM_ArchiveStories),
                GeneralPreferencesActivity.this,
                prefTitle,
                prefIcon,
                prefCheck,
                null,
                null,
                prefDivider,
                clickListener,
                null
        );
    }

    private NotificationReactionCell notificationReactionCell;
    private SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow selectReactionDialog;

    private void showNotificationReactionDialog(View anchor) {
        if (selectReactionDialog != null) {
            return;
        }
        final int account = currentAccount;
        final long ownerUid = getUserConfig().getClientUserId();
        final int generation = uiGeneration;
        if (!uiAlive || ownerUid <= 0) return;
        final SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[] popup = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow[1];
        SelectAnimatedEmojiDialog popupLayout = new SelectAnimatedEmojiDialog(this, getContext(), false, 0, SelectAnimatedEmojiDialog.TYPE_SET_DEFAULT_REACTION, null) {
            private boolean isCurrentPicker() {
                return uiAlive && generation == uiGeneration && currentAccount == account
                        && UserConfig.selectedAccount == account && selectReactionDialog == popup[0]
                        && popup[0] != null && getUserConfig().getClientUserId() == ownerUid;
            }

            @Override
            protected void onEmojiSelected(View emojiView, Long documentId, TLRPC.Document document, TL_stars.TL_starGiftUnique gift, Integer until) {
                if (documentId == null || !isCurrentPicker()) {
                    return;
                }
                if (!UserConfig.getInstance(currentAccount).isPremium()) {

                    if (popup[0] != null) {
                        selectReactionDialog = null;
                        popup[0].dismiss();
                    }
                    schedulePremiumReactionBulletin();
                    return;
                }
                if (!AppConfig.NotificationReactions.set(account, ownerUid, "animated_" + documentId,
                        document != null ? MessageObject.getEmoji(document) : null)) return;
                if (notificationReactionCell != null) notificationReactionCell.update(true);
                if (popup[0] != null) {
                    selectReactionDialog = null;
                    popup[0].dismiss();
                }
            }

            @Override
            protected void onReactionClick(ImageViewEmoji emoji, ReactionsLayoutInBubble.VisibleReaction reaction) {
                if (!isCurrentPicker() || reaction == null || !AppConfig.NotificationReactions.set(
                        account, ownerUid, reaction.emojicon, reaction.emojicon)) return;
                if (notificationReactionCell != null) notificationReactionCell.update(true);
                if (popup[0] != null) {
                    selectReactionDialog = null;
                    popup[0].dismiss();
                }
            }
        };
        String selectedReaction = AppConfig.getNotificationReaction(currentAccount);
        if (selectedReaction != null && selectedReaction.startsWith("animated_")) {
            try {
                popupLayout.setSelected(Long.parseLong(selectedReaction.substring(9)));
            } catch (Exception ignored) {}
        }
        List<TLGen_AvailableReaction> availableReactions = getMediaDataController().getReactionsList();
        ArrayList<ReactionsLayoutInBubble.VisibleReaction> reactions = new ArrayList<>(20);
        for (int i = 0; i < availableReactions.size(); ++i) {
            ReactionsLayoutInBubble.VisibleReaction reaction = new ReactionsLayoutInBubble.VisibleReaction();
            reaction.emojicon = availableReactions.get(i).reaction;
            reactions.add(reaction);
        }
        popupLayout.setRecentReactions(reactions);
        popupLayout.setSaveState(3);
        popup[0] = selectReactionDialog = new SelectAnimatedEmojiDialog.SelectAnimatedEmojiDialogWindow(popupLayout, LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT) {
            @Override
            public void dismiss() {
                super.dismiss();
                if (selectReactionDialog == this) selectReactionDialog = null;
            }
        };
        popup[0].showAsDropDown(anchor, 0, -anchor.getMeasuredHeight() / 2, Gravity.TOP | Gravity.RIGHT);
        popup[0].dimBehind();
    }

    private void schedulePremiumReactionBulletin() {
        if (premiumBulletinRunnable != null) {
            AndroidUtilities.cancelRunOnUIThread(premiumBulletinRunnable);
        }
        final int generation = uiGeneration;
        premiumBulletinRunnable = () -> {
            if (!uiAlive || generation != uiGeneration || getParentActivity() == null) {
                return;
            }
            BulletinFactory.of(GeneralPreferencesActivity.this)
                    .createSimpleBulletin(R.raw.info, getString(R.string.NM_PremiumReactionRequired))
                    .show();
        };
        AndroidUtilities.runOnUIThread(premiumBulletinRunnable, 200);
    }

    private static int nextConfigCode = 49801;
    private volatile ConfigRequest configRequest;

    private static final class ConfigRequest {
        final int code, generation, account, login;
        final long owner;
        final boolean export;
        final java.lang.ref.WeakReference<Activity> host;
        boolean started, retryAllowed;

        ConfigRequest(GeneralPreferencesActivity page, Activity activity, boolean export) {
            code = nextConfigCode++;
            if (nextConfigCode >= 50000) nextConfigCode = 49801;
            this.export = export;
            generation = page.uiGeneration;
            account = page.currentAccount;
            UserConfig user = UserConfig.getInstance(account);
            owner = user.getClientUserId();
            login = user.loginTime;
            host = new java.lang.ref.WeakReference<>(activity);
        }

        boolean current(GeneralPreferencesActivity page) {
            if (page == null || page.configRequest != this || !page.uiAlive || generation != page.uiGeneration
                    || page.currentAccount != account || UserConfig.selectedAccount != account) return false;
            UserConfig user = UserConfig.getInstance(account);
            return owner != 0 && user.getClientUserId() == owner && login == user.loginTime;
        }

        boolean attached(GeneralPreferencesActivity page) {
            Activity activity = host.get();
            return current(page) && !page.isFinished && !page.isFinishing()
                    && activity != null && page.getParentActivity() == activity
                    && !activity.isFinishing() && !activity.isDestroyed()
                    && (page.getParentLayout() == null || page.getParentLayout().getLastFragment() == page);
        }
    }

    private void exportConfig() {
        chooseConfig(true);
    }

    private void importConfig() {
        chooseConfig(false);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (configRequest != null && !configRequest.started) configRequest.retryAllowed = true;
    }

    private void chooseConfig(boolean export) {
        Activity activity = getParentActivity();
        if (activity == null || !uiAlive || currentAccount != UserConfig.selectedAccount) return;
        if (configRequest != null && configRequest.attached(this)
                && (configRequest.started || !configRequest.retryAllowed)) return;
        ConfigRequest request = new ConfigRequest(this, activity, export);
        configRequest = request;
        if (!request.attached(this)) {
            configRequest = null;
            return;
        }
        try {
            Intent intent = new Intent(export ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType(export ? "application/json" : "*/*");
            if (export) intent.putExtra(Intent.EXTRA_TITLE, "nimarkogram_config.json");
            startActivityForResult(intent, request.code);
        } catch (RuntimeException e) {
            finishConfig(request, null);
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        ConfigRequest request = configRequest;
        if (request == null || request.code != requestCode || request.started) return;
        if (resultCode != Activity.RESULT_OK || !request.attached(this)) {
            configRequest = null;
            return;
        }
        if (data == null || data.getData() == null) {
            finishConfig(request, null);
            return;
        }
        request.started = true;
        Uri uri = data.getData();
        java.lang.ref.WeakReference<GeneralPreferencesActivity> page = new java.lang.ref.WeakReference<>(this);
        try {
            android.content.ContentResolver resolver = getParentActivity().getApplicationContext().getContentResolver();
            new Thread(() -> transferConfig(page, request, resolver, uri), "ConfigDocument").start();
        } catch (RuntimeException e) {
            finishConfig(request, null);
        }
    }

    private static void transferConfig(java.lang.ref.WeakReference<GeneralPreferencesActivity> page,
                                       ConfigRequest request, android.content.ContentResolver resolver, Uri uri) {
        String result = null;
        try {
            if (!request.current(page.get())) return;
            if (request.export) {
                byte[] contents = ConfigBackup.exportJson().getBytes(StandardCharsets.UTF_8);
                if (!request.current(page.get())) return;
                try (OutputStream os = resolver.openOutputStream(uri)) {
                    if (!request.current(page.get())) return;
                    os.write(contents);
                    os.flush();
                }
                result = "";
            } else {
                result = readConfig(resolver, uri);
            }
        } catch (Exception ignored) {
        } finally {
            final String payload = result;
            AndroidUtilities.runOnUIThread(() -> {
                GeneralPreferencesActivity target = page.get();
                if (target != null) target.finishConfig(request, payload);
            });
        }
    }

    private void finishConfig(ConfigRequest request, String payload) {
        if (configRequest != request) return;
        boolean valid = request.attached(this);
        configRequest = null;
        if (!valid) return;
        int message = R.string.NM_Config_Error;
        if (payload != null) {
            if (request.export) {
                message = R.string.NM_Config_Exported;
            } else {
                try {
                    if (ConfigBackup.looksLikeBackup(payload) && ConfigBackup.importJson(payload, () -> {
                        if (uiAlive && request.generation == uiGeneration && getParentActivity() != null
                                && currentAccount == request.account && currentAccount == UserConfig.selectedAccount
                                && getUserConfig().getClientUserId() == request.owner && getUserConfig().loginTime == request.login) {
                            showRestartBulletin();
                        }
                    })) return;
                    message = R.string.NM_Config_ImportEmpty;
                } catch (Exception ignored) {
                }
            }
        }
        Toast.makeText(getContext(), getString(message), Toast.LENGTH_SHORT).show();
    }

    private static String readConfig(android.content.ContentResolver resolver, Uri uri) throws IOException {
        try (InputStream is = resolver.openInputStream(uri)) {
            if (is == null) throw new IOException("Unable to open config");
            try (AssetFileDescriptor afd = resolver.openAssetFileDescriptor(uri, "r")) {
                if (afd != null && afd.getLength() > MAX_CONFIG_IMPORT_BYTES) throw new IOException("Config is too large");
            }
            ByteArrayOutputStream bos = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) != -1) {
                if (n > MAX_CONFIG_IMPORT_BYTES - bos.size()) throw new IOException("Config is too large");
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private class NotificationReactionCell extends FrameLayout implements NotificationCenter.NotificationCenterDelegate {
        private final TextView textView;
        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable imageDrawable;

        NotificationReactionCell(Context context) {
            super(context);
            setBackground(Theme.getSelectorDrawable(false));
            textView = new TextView(context);
            textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            textView.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
            textView.setText(getString(R.string.NM_NotificationReactionEmoji));
            textView.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            addView(textView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL, LocaleController.isRTL ? 56 : 21, 10, LocaleController.isRTL ? 21 : 56, 10));
            setMinimumHeight(AndroidUtilities.dp(50));
            setOnLongClickListener(v -> SettingsLinks.shareSetting(GeneralPreferencesActivity.this, v,
                    SettingsSearchIndex.SCREEN_GENERAL, notificationReactionEmojiRow));
            imageDrawable = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, AndroidUtilities.dp(24));
            setOnClickListener(v -> showNotificationReactionDialog(NotificationReactionCell.this));
        }

        void update(boolean animated) {
            String r = AppConfig.getNotificationReaction(currentAccount);
            if (r == null || r.isEmpty()) {
                r = getMediaDataController().getDoubleTapReaction();
            }
            if (r != null && r.startsWith("animated_")) {
                try {
                    imageDrawable.set(Long.parseLong(r.substring(9)), animated);
                    return;
                } catch (Exception ignore) {}
            }
            if (r != null) {
                TLGen_AvailableReaction reaction = getMediaDataController().getReactionsMap().get(r);
                if (reaction != null && reaction.static_icon != null) {
                    imageDrawable.set(reaction.static_icon, animated);
                    return;
                }
                if (!r.isEmpty() && !r.startsWith("animated_")) {
                    imageDrawable.set(org.telegram.messenger.Emoji.getEmojiDrawable(r), animated);
                    return;
                }
            }
            imageDrawable.set((TLRPC.Document) null, animated);
        }

        private void updateImageBounds() {
            int side = imageDrawable.getIntrinsicWidth();
            int left = LocaleController.isRTL ? AndroidUtilities.dp(21) : getWidth() - side - AndroidUtilities.dp(21);
            int top = (getHeight() - imageDrawable.getIntrinsicHeight()) / 2;
            imageDrawable.setBounds(left, top, left + side, top + imageDrawable.getIntrinsicHeight());
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            updateImageBounds();
            imageDrawable.draw(canvas);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            super.onMeasure(
                    MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
            );
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (id == NotificationCenter.reactionsDidLoad && isAttachedToWindow()) {
                update(app.nimarkogram.messenger.ui.MessageMenuTelegramPlus.shouldAnimate());
            }
        }

        @Override
        protected void onDetachedFromWindow() {
            NotificationCenter.getGlobalInstance().removeObserver(this, NotificationCenter.reactionsDidLoad);
            super.onDetachedFromWindow();
            imageDrawable.detach();
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            imageDrawable.attach();
            NotificationCenter.getGlobalInstance().addObserver(this, NotificationCenter.reactionsDidLoad);
            update(false);
        }
    }

}
