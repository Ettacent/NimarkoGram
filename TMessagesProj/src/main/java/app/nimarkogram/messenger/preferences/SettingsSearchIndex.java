/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import app.nimarkogram.messenger.infocards.preferences.InfoCardsPreferencesActivity;
import app.nimarkogram.messenger.infocards.InfoCardsConfig;
import app.nimarkogram.messenger.banners.BannerConfig;
import app.nimarkogram.messenger.banners.BannerController;
import app.nimarkogram.messenger.camera.CameraXUtils;
import app.nimarkogram.messenger.utils.VibrateUtils;
import app.nimarkogram.messenger.utils.ui.MainTabsManager;
import app.nimarkogram.messenger.distribution.ClientRelays;

import android.os.Build;
import android.util.SparseArray;
import android.text.TextUtils;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Components.InstantCameraViewBase;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.io.File;
import java.text.Normalizer;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.distribution.ClientPlugins;

final class SettingsSearchIndex {

    static final int SCREEN_GENERAL = 1;
    static final int SCREEN_APPEARANCE = 2;
    static final int SCREEN_CHATS = 3;
    static final int SCREEN_CAMERA = 4;
    static final int SCREEN_PRIVACY = 5;
    static final int SCREEN_PLUGINS = 6;
    static final int SCREEN_MEDIA = 7;
    static final int SCREEN_BANNERS = 8;
    static final int SCREEN_BYPASS = 9;
    static final int SCREEN_TEXT_ANIMATION = 10;
    static final int SCREEN_INFO_CARDS = 11;
    static final int SCREEN_ADVANCED = 12;
    static final int SCREEN_FOLDERS = 13;
    static final int SCREEN_BOTTOM_TABS = 14;
    static final int SCREEN_MESSAGES_PROFILES = 15;
    static final int SCREEN_MESSAGE_MENU = 16;
    static final int SCREEN_MESSAGE_MENU_ITEMS = 17;
    static final int SCREEN_MESSAGE_FILTERS = 18;
    static final int SCREEN_RECENT = 19;
    static final int SCREEN_MESSAGE_MENU_ORDER = 20;
    static final int SCREEN_WHITELIST = 21;
    static final int SCREEN_PLUGIN_SETTINGS = 22;
    static final int SCREEN_ROUND_VIDEO = 23;
    static final int SCREEN_ABOUT = 24;
    static final int ACTION_CHANNEL = 103;
    static final int ACTION_UPDATES = 100;
    static final int ACTION_SOURCE = 101;
    static final int ACTION_RESTART = 102;

    static boolean hasSourceResult(List<Entry> results) {
        for (Entry entry : results) {
            if (entry.screen == SCREEN_BOTTOM_TABS && entry.itemId == BottomTabsPreferencesActivity.ID_SHOW_SOURCE) return true;
        }
        return false;
    }

    static int sourceTitleRes(int account) {
        return AppConfig.showMainTabs && UserConfig.isValidAccount(account)
                ? MainTabsManager.INSTANCE.sourceTabTitle(account) : 0;
    }

    static final class Entry {
        final int guid;
        final int screen;
        final int itemId;
        final int titleRes;
        final int summaryRes;
        final int iconRes;
        final int pathFirstRes;
        final int pathSecondRes;
        final boolean featured;
        final boolean section;
        private String indexedTitle, indexedSummary, indexedFirst, indexedSecond, indexedExtra;
        private String normalizedSearchText;
        private String transliteratedSearchText;

        Entry(int guid, int screen, int itemId, int titleRes, int summaryRes, int iconRes,
              int pathFirstRes, int pathSecondRes, boolean featured) {
            this(guid, screen, itemId, titleRes, summaryRes, iconRes, pathFirstRes, pathSecondRes, featured, false);
        }

        Entry(int guid, int screen, int itemId, int titleRes, int summaryRes, int iconRes,
              int pathFirstRes, int pathSecondRes, boolean featured, boolean section) {
            this.section = section;
            this.guid = guid;
            this.screen = screen;
            this.itemId = itemId;
            this.titleRes = titleRes;
            this.summaryRes = summaryRes != 0 ? summaryRes : fallbackDescriptionRes(titleRes);
            this.iconRes = iconRes;
            this.pathFirstRes = pathFirstRes;
            this.pathSecondRes = pathSecondRes;
            this.featured = featured;
        }

        String title() {
            return LocaleController.getString(titleRes);
        }

        String resultTitle(int account) {
            if (screen == SCREEN_BOTTOM_TABS && itemId == BottomTabsPreferencesActivity.ID_SHOW_SOURCE) {
                int source = sourceTitleRes(account);
                if (source != 0) return LocaleController.formatString(R.string.NM_BT_ShowSourceButton, LocaleController.getString(source));
            }
            return title();
        }

        String summary() {
            return summaryRes == 0 ? "" : LocaleController.getString(summaryRes);
        }

        private int secondPathResource() {
            return screen == SCREEN_INFO_CARDS && itemId == 0 && ClientPlugins.supported()
                    ? R.string.NM_Cat_Appearance : pathSecondRes;
        }

        String[] path() {
            int second = secondPathResource();
            if (second != 0) {
                return new String[]{LocaleController.getString(pathFirstRes), LocaleController.getString(second)};
            }
            return pathFirstRes == 0 ? null : new String[]{LocaleController.getString(pathFirstRes)};
        }

        boolean matches(String normalizedQuery, String[] queryTokens, String[] transliteratedTokens, int account) {
            if (TextUtils.isEmpty(normalizedQuery)) {
                return featured && (screen != SCREEN_INFO_CARDS || !ClientPlugins.supported());
            }
            ensureSearchText(account);
            for (int i = 0; i < queryTokens.length; i++) {
                String token = queryTokens[i];
                String transliteratedToken = transliteratedTokens[i];
                if (!token.isEmpty()
                        && !normalizedSearchText.contains(token)
                        && !transliteratedSearchText.contains(token)
                        && (transliteratedToken.isEmpty()
                        || !normalizedSearchText.contains(transliteratedToken)
                        && !transliteratedSearchText.contains(transliteratedToken))) {
                    return false;
                }
            }
            return true;
        }

        private void ensureSearchText(int account) {
            String label = title();
            String description = summaryRes == 0 ? null : summary();
            String first = pathFirstRes == 0 ? null : LocaleController.getString(pathFirstRes);
            int secondRes = secondPathResource();
            String second = secondRes == 0 ? null : LocaleController.getString(secondRes);
            String extra = null;
            if (screen == SCREEN_BOTTOM_TABS && itemId == BottomTabsPreferencesActivity.ID_SHOW_SOURCE) {
                extra = resultTitle(account);
            } else if (screen == SCREEN_MESSAGE_MENU_ORDER && itemId == 0) {
                extra = LocaleController.getString(R.string.NM_PV_OrderTitle);
            } else if (titleRes == R.string.NM_Slider_RecentEmojisAndStickers) {
                extra = LocaleController.getString(R.string.NM_CH_RecentEmojisStickers);
            } else if (screen == SCREEN_CHATS && itemId == 0) {
                extra = LocaleController.getString(R.string.NM_Cat_Chats);
            } else if (screen == SCREEN_CHATS && itemId == ChatsPreferencesActivity.localPremiumEmojisRow) {
                extra = LocaleController.getString(R.string.NM_SettingsSectionGiftsEmoji);
            } else if (screen == SCREEN_CHATS && itemId == ChatsPreferencesActivity.noiseSuppressionRow) {
                extra = LocaleController.getString(R.string.AudioRecorderSettings) + " "
                        + LocaleController.getString(R.string.AudioRecorderNoiseSuppressionRNNoise);
            } else if (screen == SCREEN_ROUND_VIDEO && itemId == 101) {
                extra = "Telegram NimarkoGram PiP " + LocaleController.getString(R.string.NM_CAM_TelegramPipHint);
            } else if (screen == SCREEN_ROUND_VIDEO && itemId == 107) {
                extra = LocaleController.getString(R.string.NM_RoundShapeCircle) + " "
                        + LocaleController.getString(R.string.NM_RoundShapeHeart) + " "
                        + LocaleController.getString(R.string.NM_RoundShapeHexagon) + " "
                        + LocaleController.getString(R.string.NM_RoundShapeSquircle);
            } else if (screen == SCREEN_ROUND_VIDEO && titleRes == R.string.RoundVideoOutputResolution) {
                extra = LocaleController.getString(R.string.NM_CAM_RoundVideoSize);
            } else if (screen == SCREEN_ROUND_VIDEO && titleRes == R.string.RoundVideoBitrate) {
                extra = LocaleController.getString(R.string.NM_CAM_RoundVideoBitrate);
            } else if (titleRes == R.string.NM_PV_MediaTitle) {
                extra = LocaleController.getString(R.string.NM_Messages_Size);
            } else if (titleRes == R.string.NM_PV_ChannelTitle) {
                extra = LocaleController.getString(R.string.NM_HideMuteUnmuteButton);
            } else if (titleRes == R.string.NM_ProfileReplyBackground) {
                extra = LocaleController.getString(R.string.NM_CP_Appearance) + " " + LocaleController.getString(R.string.NM_CP_AppearanceHint);
            } else if (titleRes == R.string.NM_CP_Pencil) {
                extra = LocaleController.getString(R.string.AP_ShowPencilIcon);
            } else if (titleRes == R.string.NM_CP_Original) {
                extra = LocaleController.getString(R.string.NM_ForwardMsgDate);
            } else if (titleRes == R.string.NM_CP_Seconds) {
                extra = LocaleController.getString(R.string.NM_MP_ShowSeconds);
            } else if (titleRes == R.string.NM_CP_Premium) {
                extra = LocaleController.getString(R.string.NM_MP_DisablePremiumStatuses);
            } else if (titleRes == R.string.NM_CP_Colors) {
                extra = LocaleController.getString(R.string.NM_MP_ReplyCustomColors);
            } else if (titleRes == R.string.NM_CP_Pattern) {
                extra = LocaleController.getString(R.string.NM_MP_ReplyBackgroundEmoji);
            } else if (titleRes == R.string.NM_CP_Modern) {
                extra = LocaleController.getString(R.string.NM_Menu_TelegramPlus);
            } else if (titleRes == R.string.NM_CP_Compact) {
                extra = LocaleController.getString(R.string.NM_MessageMenuCompactLayout);
            } else if (titleRes == R.string.NM_MM_MessageMenuItems) {
                extra = LocaleController.getString(R.string.NM_MessageMenuItems);
            } else if (titleRes == R.string.NM_InAppNotifications || titleRes == R.string.NM_InAppNotificationsPreview) {
                extra = GeneralPreferencesActivity.notificationSearchTerms();
            } else if (titleRes == R.string.NimarkoDisableVMAutoplay) {
                extra = LocaleController.getString(R.string.NM_DisableVoiceAutoNext_SearchTerms);
            }
            if (screen == SCREEN_MESSAGES_PROFILES && itemId > 0) {
                String alias = LocaleController.getString(R.string.NM_CP_Appearance);
                extra = extra == null ? alias : extra + " " + alias;
            }
            if (normalizedSearchText != null && transliteratedSearchText != null
                    && TextUtils.equals(indexedTitle, label) && TextUtils.equals(indexedSummary, description)
                    && TextUtils.equals(indexedFirst, first) && TextUtils.equals(indexedSecond, second)
                    && TextUtils.equals(indexedExtra, extra)) {
                return;
            }
            StringBuilder text = new StringBuilder(label);
            if (screen == ACTION_CHANNEL) text.append(" @").append(SettingsLinks.CHANNEL);
            if (description != null) text.append(' ').append(description);
            if (first != null) text.append(' ').append(first);
            if (second != null) text.append(' ').append(second);
            if (extra != null) text.append(' ').append(extra);
            normalizedSearchText = normalizeForMatching(text.toString());
            transliteratedSearchText = normalizeForMatching(
                    LocaleController.getInstance().getTranslitString(normalizedSearchText));
            indexedTitle = label;
            indexedSummary = description;
            indexedFirst = first;
            indexedSecond = second;
            indexedExtra = extra;
        }
    }

    private static final List<Entry> ENTRIES = createEntries();
    private static final SparseArray<SparseArray<Entry>> ROWS = new SparseArray<>();
    static {
        for (Entry entry : ENTRIES) {
            if (entry.itemId <= 0) continue;
            SparseArray<Entry> screen = ROWS.get(entry.screen);
            if (screen == null) ROWS.put(entry.screen, screen = new SparseArray<>());
            screen.put(entry.itemId, entry);
        }
    }

    private static List<Entry> createEntries() {
        ArrayList<Entry> entries = new ArrayList<>();
        int[] guid = {1};

        page(entries, guid, SCREEN_GENERAL, R.string.NM_Cat_General, R.string.NM_OverviewGeneral,
                R.drawable.msg_settings_solar);
        page(entries, guid, SCREEN_APPEARANCE, R.string.NM_Cat_Appearance, R.string.NM_OverviewAppearance,
                R.drawable.msg_theme_solar);
        page(entries, guid, SCREEN_CHATS, R.string.NM_ChatsMedia, R.string.NM_OverviewChats,
                R.drawable.msg_msgbubble3_solar);
        page(entries, guid, SCREEN_PRIVACY, R.string.NM_Cat_Privacy, R.string.NM_OverviewPrivacy,
                R.drawable.msg_secret_solar);
        page(entries, guid, SCREEN_BYPASS, R.string.NM_WSB_Title, R.string.NM_OverviewBypass,
                R.drawable.msg_satellite_solar);
        page(entries, guid, SCREEN_PLUGINS, R.string.Plugins, R.string.NM_OverviewPlugins, R.drawable.msg_plugins);
        page(entries, guid, SCREEN_INFO_CARDS, R.string.NM_CARDS_Title, R.string.NM_OverviewCards, R.drawable.msg_search_solar);
        page(entries, guid, SCREEN_ABOUT, R.string.NM_About, R.string.NM_OverviewAbout, R.drawable.msg_info_solar);
        page(entries, guid, SCREEN_CAMERA, R.string.NM_Cat_Camera, R.string.NM_CameraSummary, R.drawable.camera_solar);
        page(entries, guid, SCREEN_MEDIA, R.string.NM_DownloadMedia, R.string.NM_SettingsSummaryMedia, R.drawable.msg_download_solar);
        page(entries, guid, SCREEN_BANNERS, R.string.NM_BAN_Title, R.string.NM_SettingsSummaryBanners, R.drawable.msg_photos_solar);
        page(entries, guid, SCREEN_TEXT_ANIMATION, R.string.NM_TA_Title, R.string.NM_SettingsSummaryTextAnimation, R.drawable.msg_edit_solar);
        page(entries, guid, SCREEN_ADVANCED, R.string.NM_SettingsAdvanced, R.string.NM_SettingsSummaryAdvanced, R.drawable.msg_log_solar);
        page(entries, guid, ACTION_UPDATES, R.string.UP_CheckForUpdates, R.string.NM_SettingsSummaryUpdates, R.drawable.msg_info_solar);
        page(entries, guid, ACTION_SOURCE, R.string.NM_HUB_SourceCode, R.string.NM_SettingsSummarySource, R.drawable.msg_link_2_solar);
        page(entries, guid, ACTION_RESTART, R.string.NM_HUB_Restart, R.string.NM_SettingsSummaryRestart, R.drawable.msg_retry_solar);
        page(entries, guid, ACTION_CHANNEL, R.string.NM_ProjectChannel, 0, R.drawable.msg_channel);

        rows(entries, guid, SCREEN_GENERAL, R.drawable.msg_settings_solar,
                R.string.NM_Cat_General, R.string.NM_SettingsSectionSystemAnimations,
                1, R.string.EP_NavigationAnimation,
                3, R.string.NM_PredictiveBackAnimation,
                9, R.string.AP_SystemEmoji,
                11, R.string.AP_Tablet_Mode);
        row(entries, guid, SCREEN_GENERAL, 4, R.string.NM_SilenceNonContacts, R.string.NM_SilenceNonContacts_Desc,
                R.drawable.msg_settings_solar, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        row(entries, guid, SCREEN_GENERAL, 21, R.string.NM_InAppNotifications, R.string.NM_InAppNotificationsDesc,
                R.drawable.msg_notifications, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        row(entries, guid, SCREEN_GENERAL, 22, R.string.NM_InAppNotificationsPreview, R.string.NM_SettingsPreviewAlert,
                R.drawable.msg_notifications, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        row(entries, guid, SCREEN_GENERAL, 6, R.string.NM_ResidentNotification, R.string.NotificationsService,
                R.drawable.msg_settings_solar, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        row(entries, guid, SCREEN_GENERAL, 17, R.string.NM_NotificationReactions, R.string.NM_NotificationReactions_Desc,
                R.drawable.msg_settings_solar, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        row(entries, guid, SCREEN_GENERAL, 18, R.string.NM_NotificationReactionEmoji, 0,
                R.drawable.msg_settings_solar, R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories);
        rows(entries, guid, SCREEN_GENERAL, R.drawable.msg_settings_solar,
                R.string.NM_Cat_General, R.string.NM_SettingsSectionNotificationsStories,
                7, R.string.NM_HideStories,
                8, R.string.NM_ArchiveStories);
        rows(entries, guid, SCREEN_GENERAL, R.drawable.msg_settings_solar,
                R.string.NM_Cat_General, R.string.NM_SettingsSectionConnection,
                12, R.string.EP_DownloadSpeedBoost,
                13, R.string.NM_GE_UploadSpeedBoost,
                14, R.string.EP_SlowNetworkMode);
        rows(entries, guid, SCREEN_GENERAL, R.drawable.msg_settings_solar,
                R.string.NM_Cat_General, R.string.NM_SettingsSectionDataBackup,
                19, R.string.NM_Config_Export,
                20, R.string.NM_Config_Import);

        rows(entries, guid, SCREEN_APPEARANCE, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionInterfaceEffects,
                4, R.string.AP_IconReplacements,
                5, R.string.NM_SwitchStyle,
                6, R.string.AP_DisableDividers);
        rows(entries, guid, SCREEN_APPEARANCE, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionNavigationHeader,
                1, R.string.AP_CenterTitle,
                2, R.string.AP_HideSearchBar,
                3, R.string.NM_SnowInHeader,
                15, R.string.NM_CustomTitle);
        row(entries, guid, SCREEN_APPEARANCE, 21, R.string.NM_IOSStyleComposer, R.string.NM_IOSStyleComposer_Desc,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionChatAppearance);
        row(entries, guid, SCREEN_APPEARANCE, 18, R.string.NM_HideBubbleTail, R.string.NM_HideBubbleTail_Desc,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionChatAppearance);
        row(entries, guid, SCREEN_APPEARANCE, 19, R.string.NM_OnlineIndicatorInGroups, R.string.NM_OnlineIndicatorInGroups_Desc,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionAvatarsStickers);
        rows(entries, guid, SCREEN_APPEARANCE, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionInterfaceEffects,
                13, R.string.NM_ForceBlur,
                10, R.string.AP_GlareOnElements,
                16, R.string.NM_MediaGlow);
        row(entries, guid, SCREEN_APPEARANCE, 31, R.string.NM_EnhancedGlassBlur,
                R.string.NM_EnhancedGlassBlur_Desc, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionInterfaceEffects);
        row(entries, guid, SCREEN_APPEARANCE, 32, R.string.NM_MotionBlur,
                R.string.NM_MotionBlur_Desc, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionInterfaceEffects);
        row(entries, guid, SCREEN_APPEARANCE, 12, R.string.NM_ForumAvatarsLikeChats,
                R.string.NM_ForumAvatarsLikeChats_Desc, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionAvatarsStickers);
        row(entries, guid, SCREEN_APPEARANCE, 22, R.string.NM_AvatarCorners, 0,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionAvatarsStickers);
        row(entries, guid, SCREEN_APPEARANCE, 23, R.string.NM_StickerSize, 0,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionAvatarsStickers);
        row(entries, guid, SCREEN_APPEARANCE, 20, R.string.NM_TimeOnStick, 0,
                R.drawable.msg_theme_solar, R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionAvatarsStickers);
        rows(entries, guid, SCREEN_APPEARANCE, R.drawable.msg_theme_solar,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionChatAppearance,
                14, R.string.NM_HideActionBarStatus,
                24, R.string.NM_PV_MediaTitle,
                25, R.string.NM_CenterTitleInChat,
                26, R.string.NM_UnreadBadgeOnBackButton,
                27, R.string.NM_CustomWallpapers,
                28, R.string.NM_SnowflakesInChat,
                29, R.string.NM_PV_ChannelTitle,
                30, R.string.NM_WeekdayNearDate);
        pageRow(entries, guid, SCREEN_FOLDERS, R.string.NM_Filters_Header, R.drawable.msg_folders,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionNavigationHeader);
        pageRow(entries, guid, SCREEN_BOTTOM_TABS, R.string.NM_MainTabs_Header, R.drawable.tabs_reorder,
                R.string.NM_Cat_Appearance, R.string.NM_SettingsSectionNavigationHeader);
        pageRow(entries, guid, SCREEN_MESSAGES_PROFILES, R.string.NM_ProfileReplyBackground, R.drawable.msg_msgbubble3,
                R.string.NM_ChatsMedia, R.string.NM_MessagesGroup);

        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionChatList,
                1, R.string.NM_SortByUnread,
                2, R.string.NM_UnarchiveOnSwipe,
                4, R.string.EP_CustomChat);
        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionInputText,
                5, R.string.NM_Slider_RecentEmojisAndStickers,
                ChatsPreferencesActivity.localPremiumEmojisRow, R.string.NM_GEN_LocalPremiumEmoji,
                17, R.string.NM_HideSendAsChannel,
                33, R.string.NM_AutoQuoteReplies,
                39, R.string.NM_PreReformRussian,
                40, R.string.NM_LatexRendering,
                41, R.string.NM_DisableSendHints);
        row(entries, guid, SCREEN_CHATS, 42, R.string.NM_DictationInsteadOfVoice,
                R.string.NM_DictationInsteadOfVoiceDesc, R.drawable.input_dictation,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionInputText);
        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionGesturesActions,
                30, R.string.NM_DoubleTapAction,
                31, R.string.NM_MsgSlideAction,
                32, R.string.NM_LeftBottomButtonAction,
                3, R.string.ForwardWithoutAuthor,
                34, R.string.NM_DisableSwipeToNext,
                35, R.string.NM_DeleteForAll,
                37, R.string.NM_DisableVibration);
        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionMediaPlayback,
                50, R.string.EP_PhotosSize,
                51, R.string.NM_PlayVideo,
                52, R.string.NM_AutoPauseVideo,
                53, R.string.NM_MSG_GifSpoilers,
                54, R.string.NM_VideoSeekDuration);
        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionReactionsEffects,
                60, R.string.NM_DisableReactionsOverlay,
                61, R.string.NM_DisableReactionAnim,
                62, R.string.NM_DisablePremStickAnim,
                63, R.string.NM_DisablePremStickAutoPlay);
        rows(entries, guid, SCREEN_CHATS, R.drawable.msg_msgbubble3_solar,
                R.string.NM_ChatsMedia, R.string.Notifications,
                70, R.string.NotificationsSound,
                71, R.string.NM_VibrateInChats);
        row(entries, guid, SCREEN_CHATS, 36, R.string.DirectShare, R.string.DirectShareInfo,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.NM_SettingsSectionTools);
        row(entries, guid, SCREEN_CHATS, 19, R.string.NM_ChatMenuShortcuts, 0,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.NM_SettingsSectionTools);
        row(entries, guid, SCREEN_CHATS, 38, R.string.NM_HideKbdOnScroll, 0,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.NM_SettingsSectionInputText);
        pageRow(entries, guid, SCREEN_MESSAGE_MENU, R.string.NM_MessageMenu, R.drawable.msg_list,
                R.string.NM_ChatsMedia, R.string.NM_MessagesGroup);
        pageRow(entries, guid, SCREEN_MESSAGE_FILTERS, R.string.NM_Message_Filtering, R.drawable.msg_notspam,
                R.string.NM_ChatsMedia, R.string.NM_SettingsSectionTools);

        row(entries, guid, SCREEN_CAMERA, 2, R.string.NM_CameraType, 0,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_CameraType);
        row(entries, guid, SCREEN_CAMERA, 10, R.string.NM_CenterCameraControlButtons,
                R.string.NM_CenterCameraControlButtons_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_Category_Camera);
        row(entries, guid, SCREEN_CHATS, 55, R.string.NM_CAM_MultiMicrophone, R.string.NM_CAM_MultiMicrophoneDesc,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.AudioRecorderGeneral);
        row(entries, guid, SCREEN_CHATS, ChatsPreferencesActivity.noiseSuppressionRow,
                R.string.AudioRecorderNoiseSuppression, R.string.AudioRecorderGeneralInfo,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.AudioRecorderGeneral);
        row(entries, guid, SCREEN_CHATS, 56, R.string.NimarkoDisableVMAutoplay, R.string.NM_DisableVoiceAutoNext_Desc,
                R.drawable.msg_msgbubble3_solar, R.string.NM_ChatsMedia, R.string.NM_SettingsSectionMediaPlayback);
        row(entries, guid, SCREEN_CHATS, 57, R.string.NM_DocViewerTitle, R.string.NM_DocViewerDescription,
                R.drawable.msg_sendfile, R.string.NM_ChatsMedia, R.string.NM_SettingsSectionMediaPlayback);
        row(entries, guid, SCREEN_CAMERA, 1, R.string.NM_DisableCam, R.string.NM_DisableCam_Desc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Category_Camera);
        row(entries, guid, SCREEN_CAMERA, 23, R.string.NM_CAM_ControlsSide, 0,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Category_Camera);
        row(entries, guid, SCREEN_ROUND_VIDEO, 0, R.string.NM_CAM_RecorderSettings, R.string.NM_SettingsSummaryRoundVideo,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 107, R.string.NM_RoundShapePicker, 0,
                R.drawable.camera_solar, R.string.NM_CAM_RecorderSettings, R.string.NM_CAM_RecordingOptions);
        row(entries, guid, SCREEN_ROUND_VIDEO, 101, R.string.NM_CAM_Recorder, R.string.NM_PV_Recorder,
                R.drawable.camera_solar, R.string.NM_CAM_RecorderSettings, R.string.NM_CAM_RecordingOptions);
        rows(entries, guid, SCREEN_ROUND_VIDEO, R.drawable.camera_solar,
                R.string.NM_CAM_RecorderSettings, R.string.NM_CAM_VideoQuality,
                102, R.string.RoundVideoOutputResolution,
                103, R.string.RoundVideoCameraResolution,
                104, R.string.RoundVideoFrameRate,
                105, R.string.RoundVideoBitrate);
        row(entries, guid, SCREEN_ROUND_VIDEO, 20, R.string.NM_CAM_SmoothModules, R.string.NM_CAM_SmoothModulesDesc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 22, R.string.NM_CAM_RoundZoomScale, R.string.NM_CAM_RoundZoomScaleDesc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 24, R.string.NM_CAM_RoundVideoTapFocus, R.string.NM_CAM_RoundVideoTapFocusDesc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 4, R.string.NM_CAM_StartingCamera, R.string.NM_CAM_RoundCameraDesc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 3, R.string.NM_CameraDualCamera, R.string.NM_CameraDualCamera_Desc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        row(entries, guid, SCREEN_ROUND_VIDEO, 5, R.string.NM_CameraUW, R.string.NM_CameraUW_Desc,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_Header_Videomessages);
        rows(entries, guid, SCREEN_ROUND_VIDEO, R.drawable.camera_solar,
                R.string.NM_CAM_RecorderSettings, R.string.NM_CAM_VideoQuality,
                17, R.string.RoundVideoOutputResolution,
                18, R.string.RoundVideoBitrate);
        rows(entries, guid, SCREEN_CAMERA, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_VideoQuality,
                7, R.string.NM_CameraQuality,
                8, R.string.NM_CAM_FpsRange,
                6, R.string.NM_CameraStabilisation);
        row(entries, guid, SCREEN_CAMERA, 11, R.string.NM_CAM_Improvements, 0,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_CAM_VideoQuality);
        row(entries, guid, SCREEN_CAMERA, 12, R.string.NM_CAM_OpticalStabilization,
                R.string.NM_CAM_OpticalStabilization_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_Improvements);
        row(entries, guid, SCREEN_CAMERA, 13, R.string.NM_CAM_ContinuousFocus,
                R.string.NM_CAM_ContinuousFocus_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_Improvements);
        row(entries, guid, SCREEN_CAMERA, 14, R.string.NM_Camera_NoiseReduction,
                R.string.NM_Camera_NoiseReduction_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_Improvements);
        row(entries, guid, SCREEN_CAMERA, 15, R.string.NM_Camera_FaceDetection,
                R.string.NM_Camera_FaceDetection_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_Improvements);
        row(entries, guid, SCREEN_CAMERA, 16, R.string.NM_Camera_UseHighRange,
                R.string.NM_Camera_UseHighRange_Desc, R.drawable.camera_solar,
                R.string.NM_Cat_Camera, R.string.NM_CAM_Improvements);

        row(entries, guid, SCREEN_PRIVACY, 1, R.string.NM_PR_HideProxy, 0,
                R.drawable.msg_secret_solar, R.string.NM_Cat_Privacy, R.string.NM_SettingsSectionHiddenItems);
        row(entries, guid, SCREEN_PRIVACY, 2, R.string.NM_PR_DeleteAccount, 0,
                R.drawable.msg_secret_solar, R.string.NM_Cat_Privacy, R.string.NM_SettingsSectionAccount);
        row(entries, guid, SCREEN_PRIVACY, 16, R.string.NM_PrivacyPolicyTitle, R.string.NM_PrivacyPolicySummary,
                R.drawable.msg2_policy, R.string.NM_Cat_Privacy, R.string.NM_SettingsSectionAccount);
        rows(entries, guid, SCREEN_PRIVACY, R.drawable.msg_secret_solar,
                R.string.NM_Cat_Privacy, R.string.NM_SettingsSectionHiddenItems,
                3, R.string.NM_PR_HideArchivedStories,
                4, R.string.NM_PR_HideArchiveList,
                14, R.string.NM_PR_OpenArchive);
        rows(entries, guid, SCREEN_PRIVACY, R.drawable.msg_secret_solar,
                R.string.NM_Cat_Privacy, R.string.NM_PR_Header_ChatProtection,
                5, R.string.NM_PR_AskBioOpenChats,
                15, R.string.NM_PR_AskBioOpenSavedMessages,
                6, R.string.NM_PR_LockedChats,
                11, R.string.NM_PR_LockedChatsTtl,
                12, R.string.NM_PR_AskBioOpenEncrypted,
                13, R.string.NM_PR_AskBioOpenArchive,
                7, R.string.NM_PR_RequireBiometricsToDelete);
        rows(entries, guid, SCREEN_PRIVACY, R.drawable.msg_secret_solar,
                R.string.NM_Cat_Privacy, R.string.NM_SettingsSectionAuthentication,
                8, R.string.NM_PR_AllowSystemPasscode,
                9, R.string.NM_PR_TestFingerprint);

        rows(entries, guid, SCREEN_FOLDERS, R.drawable.msg_folders,
                R.string.NM_Cat_Appearance, R.string.NM_Filters_Header,
                1, R.string.NM_FO_TabsHideAllChats,
                2, R.string.NM_FO_TabsNoCounter,
                3, R.string.NM_FO_TabStyle,
                4, R.string.NM_FO_TabStyleStroke,
                5, R.string.NM_FO_FolderNameInHeader,
                6, R.string.NM_FO_FoldersAtBottom);
        rows(entries, guid, SCREEN_BOTTOM_TABS, R.drawable.tabs_reorder,
                R.string.NM_Cat_Appearance, R.string.NM_MainTabs_Header,
                1, R.string.NM_BT_ShowTabs,
                2, R.string.NM_BT_ShowTabsTitle,
                4, R.string.NM_BT_ForceOpenChats,
                5, R.string.NM_BT_ShowSearchInTabs,
                6, R.string.Reset);
        row(entries, guid, SCREEN_BOTTOM_TABS, BottomTabsPreferencesActivity.ID_SHOW_SOURCE,
                R.string.NM_BT_SourceNavigation, R.string.NM_CP_Sources, R.drawable.tabs_reorder,
                R.string.NM_Cat_Appearance, R.string.NM_MainTabs_Header);
        row(entries, guid, SCREEN_BOTTOM_TABS, BottomTabsPreferencesActivity.ID_SHOW_FEED,
                R.string.NM_Feed_Title, R.string.NM_BT_Feed_Desc, R.drawable.news_chats,
                R.string.NM_Cat_Appearance, R.string.NM_MainTabs_Header);
        rows(entries, guid, SCREEN_RECENT, R.drawable.msg_reactions2,
                R.string.NM_ChatsMedia, R.string.NM_Slider_RecentEmojisAndStickers,
                1, R.string.Emoji,
                2, R.string.AccDescrStickers);

        row(entries, guid, SCREEN_PLUGINS, 2, R.string.PluginsEngine, 0,
                R.drawable.msg_plugins, R.string.Plugins, 0);
        rows(entries, guid, SCREEN_PLUGIN_SETTINGS, R.drawable.msg_plugins,
                R.string.Plugins, R.string.PluginsEngine,
                ClientPlugins.compactId(), R.string.PluginsCompactView,
                ClientPlugins.safeModeId(), R.string.PluginsSafeMode,
                ClientPlugins.artId(), R.string.PluginsDisableArt);

        rows(entries, guid, SCREEN_MESSAGES_PROFILES, R.drawable.msg_customize,
                R.string.NM_ProfileReplyBackground, R.string.Message,
                MessagesAndProfilesPreferencesActivity.SETTING_SHOW_SECONDS, R.string.NM_CP_Seconds,
                MessagesAndProfilesPreferencesActivity.SETTING_EDITED, R.string.NM_CP_Pencil,
                MessagesAndProfilesPreferencesActivity.SETTING_FORWARD_DATE, R.string.NM_CP_Original,
                MessagesAndProfilesPreferencesActivity.SETTING_REPLY_BACKGROUND, R.string.NM_MP_ReplyBackground,
                MessagesAndProfilesPreferencesActivity.SETTING_REPLY_COLORS, R.string.NM_CP_Colors,
                MessagesAndProfilesPreferencesActivity.SETTING_REPLY_EMOJI, R.string.NM_CP_Pattern);
        rows(entries, guid, SCREEN_MESSAGES_PROFILES, R.drawable.msg_customize,
                R.string.NM_ProfileReplyBackground, R.string.NM_MP_CustomizeProfile,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_CHANNEL, R.string.NM_MP_ProfileChannelPreview,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_ID_DC, R.string.NM_MP_ShowIdDc,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_BIRTHDAY, R.string.NM_MP_ProfileBirthDatePreview,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_BUSINESS, R.string.NM_MP_ProfileBusinessPreview,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_PREMIUM, R.string.NM_CP_Premium,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_COLOR, R.string.NM_MP_ProfileBackgroundColor,
                MessagesAndProfilesPreferencesActivity.SETTING_PROFILE_EMOJI, R.string.NM_MP_ProfileBackgroundEmoji);

        rows(entries, guid, SCREEN_MEDIA, R.drawable.msg_download_solar,
                R.string.NM_DownloadMedia, 0,
                100, R.string.NM_NM_AutoDownload);
        rows(entries, guid, SCREEN_MEDIA, R.drawable.msg_download_solar,
                R.string.NM_DownloadMedia, R.string.NM_NM_YtFormat,
                101, R.string.NM_NM_YtAsk,
                102, R.string.NM_NM_FormatVideo,
                103, R.string.NM_NM_FormatAudio);
        row(entries, guid, SCREEN_MEDIA, 104, R.string.NM_MediaSendChoiceSetting,
                R.string.NM_MediaSendChoiceDescription, R.drawable.msg_download_solar,
                R.string.NM_DownloadMedia, R.string.NM_SettingsSectionDownloads);
        row(entries, guid, SCREEN_TEXT_ANIMATION, 200, R.string.NM_TA_Master, R.string.NM_TA_Master_Desc,
                R.drawable.msg_edit_solar, R.string.NM_TA_Title, R.string.NM_TA_HeaderMain);
        rows(entries, guid, SCREEN_TEXT_ANIMATION, R.drawable.msg_edit_solar,
                R.string.NM_TA_Title, R.string.NM_TA_HeaderEffects,
                201, R.string.NM_TA_Appear,
                202, R.string.NM_TA_Cursor,
                203, R.string.NM_TA_Delete,
                204, R.string.NM_TA_Spoiler);
        row(entries, guid, SCREEN_BANNERS, 100, R.string.NM_BAN_Enable, R.string.NM_BAN_EnableHint,
                R.drawable.msg_photos_solar, R.string.NM_BAN_Title, 0);
        row(entries, guid, SCREEN_BANNERS, 101, R.string.NM_BAN_StatusLabel, 0,
                R.drawable.msg_info, R.string.NM_BAN_Title, R.string.NM_BAN_GlobalHeader);
        row(entries, guid, SCREEN_BANNERS, 102, R.string.NM_BAN_ChangeGlobal, 0,
                R.drawable.msg_edit, R.string.NM_BAN_Title, R.string.NM_BAN_GlobalHeader);
        row(entries, guid, SCREEN_BANNERS, 103, R.string.NM_BAN_Attach, 0,
                R.drawable.settings_language, R.string.NM_BAN_Title, R.string.NM_BAN_GlobalHeader);
        row(entries, guid, SCREEN_BANNERS, 104, R.string.NM_BAN_HideAvatar, R.string.NM_BAN_HideAvatarHint,
                R.drawable.msg_photos_solar, R.string.NM_BAN_Title, R.string.NM_SettingsSectionDisplay);
        row(entries, guid, SCREEN_BANNERS, 106, R.string.NM_BAN_PickLocal, 0,
                R.drawable.msg_photos_solar, R.string.NM_BAN_Title, R.string.NM_BAN_LocalHeader);
        row(entries, guid, SCREEN_BANNERS, 107, R.string.NM_BAN_DeleteLocal, 0,
                R.drawable.msg_delete, R.string.NM_BAN_Title, R.string.NM_BAN_LocalHeader);
        row(entries, guid, SCREEN_BANNERS, 108, R.string.NM_BAN_AvatarBanner, 0,
                R.drawable.settings_account, R.string.NM_BAN_Title, R.string.NM_BAN_LocalHeader);
        row(entries, guid, SCREEN_BANNERS, 109, R.string.NM_BAN_LiteMode, R.string.NM_BAN_LiteModeHint,
                R.drawable.msg_photos_solar, R.string.NM_BAN_Title, R.string.NM_SettingsSectionDisplay);
        rows(entries, guid, SCREEN_BYPASS, R.drawable.msg_satellite_solar,
                R.string.NM_WSB_Title, R.string.NM_SettingsSectionConnection,
                200, R.string.NM_WSB_Enable,
                201, R.string.NM_WSB_StatusTitle,
                202, R.string.NM_WSB_OpenProxySettings);
        rows(entries, guid, SCREEN_BYPASS, R.drawable.msg_satellite_solar,
                R.string.NM_WSB_Title, R.string.NM_WSB_MiscHeader,
                204, R.string.NM_WSB_VoIP_Enable,
                205, R.string.NM_WSB_SuspendOnVpn);
        pageRow(entries, guid, SCREEN_WHITELIST, R.string.NM_WL_Title, R.drawable.msg_satellite_solar,
                R.string.NM_WSB_Title, R.string.NM_WL_Network);
        row(entries, guid, SCREEN_WHITELIST, 301, R.string.NM_WL_Enable, R.string.NM_WL_About,
                R.drawable.msg_satellite_solar, R.string.NM_WSB_Title, R.string.NM_WL_Title);
        rows(entries, guid, SCREEN_WHITELIST, R.drawable.msg_satellite_solar,
                R.string.NM_WSB_Title, R.string.NM_WL_Title,
                302, R.string.NM_WL_Status,
                304, R.string.NM_WL_Expiry,
                305, R.string.NM_WL_Price);
        rows(entries, guid, SCREEN_INFO_CARDS, R.drawable.msg_search_solar,
                R.string.NM_CARDS_Title, R.string.NM_CARDS_GeneralHeader,
                100, R.string.NM_CARDS_Enable,
                101, R.string.NM_CARDS_InfiniteScroll,
                102, R.string.NM_CARDS_AutoScroll,
                103, R.string.NM_CARDS_Side);
        rows(entries, guid, SCREEN_INFO_CARDS, R.drawable.msg_search_solar,
                R.string.NM_CARDS_Title, R.string.NM_SettingsSectionContent,
                104, R.string.NM_CardsCustom_Create,
                1001, R.string.NM_CARDS_NameWeather,
                1002, R.string.NM_CARDS_NameGram,
                1004, R.string.NM_CARDS_NameUsd,
                1005, R.string.NM_CARDS_NameStorage,
                1006, R.string.NM_CARDS_NameProxy);
        rows(entries, guid, SCREEN_ADVANCED, R.drawable.msg_log_solar,
                R.string.NM_SettingsAdvanced, R.string.NM_SettingsSectionInterfaceInput,
                9, R.string.NM_DBG_ShowAccounts,
                6, R.string.NM_DBG_OldTimeStyle,
                7, R.string.NM_DBG_ReplacePunctuation,
                8, R.string.NM_DBG_EditTextFix);
        rows(entries, guid, SCREEN_ADVANCED, R.drawable.msg_log_solar,
                R.string.NM_SettingsAdvanced, R.string.NM_SettingsSectionMediaRecording,
                2, R.string.NM_DBG_AudioSource,
                5, R.string.NM_DBG_HideVideoTimestamp,
                11, R.string.NM_DBG_SendMaxQuality);
        rows(entries, guid, SCREEN_ADVANCED, R.drawable.msg_log_solar,
                R.string.NM_SettingsAdvanced, R.string.NM_SettingsSectionDiagnosticsCompatibility,
                1, R.string.NM_DBG_ShowRPCErrors,
                3, R.string.NM_DBG_JacksonJSONProvider);

        pageRow(entries, guid, SCREEN_MESSAGE_MENU_ITEMS, R.string.NM_MM_MessageMenuItems, R.drawable.msg_settings,
                R.string.NM_ChatsMedia, R.string.NM_MessageMenu);
        pageRow(entries, guid, SCREEN_MESSAGE_MENU_ORDER, R.string.NM_Menu_Reorder, R.drawable.msg_reorder,
                R.string.NM_ChatsMedia, R.string.NM_MessageMenu);
        row(entries, guid, SCREEN_MESSAGE_MENU, MessageMenuPreferencesActivity.SETTING_MODERN_MENU,
                R.string.NM_CP_Modern, R.string.NM_CP_ModernHint,
                R.drawable.msg_list, R.string.NM_ChatsMedia, R.string.NM_MessageMenu);
        row(entries, guid, SCREEN_MESSAGE_MENU, MessageMenuPreferencesActivity.SETTING_COMPACT_LAYOUT,
                R.string.NM_CP_Compact, R.string.NM_CP_CompactHint,
                R.drawable.msg_list, R.string.NM_ChatsMedia, R.string.NM_MessageMenu);
        row(entries, guid, SCREEN_MESSAGE_MENU, MessageMenuPreferencesActivity.SETTING_HAPTIC,
                R.string.NM_Menu_Haptic, R.string.NM_CP_VibrationHint,
                R.drawable.msg_list, R.string.NM_ChatsMedia, R.string.NM_MessageMenu);
        rows(entries, guid, SCREEN_MESSAGE_FILTERS, R.drawable.msg_notspam,
                R.string.NM_ChatsMedia, R.string.NM_Message_Filtering,
                1, R.string.NM_MF_Filter,
                2, R.string.NM_MF_Field,
                3, R.string.NM_MF_Translit,
                4, R.string.NM_MF_Exact_Words,
                5, R.string.NM_MF_Exclusions,
                6, R.string.NM_MF_Entities,
                7, R.string.NM_MF_HideAll,
                8, R.string.NM_Message_Filtering_Collapse,
                9, R.string.NM_MF_Transparent,
                10, R.string.NM_MF_UseRegex,
                11, R.string.NM_MF_RegexPatterns,
                12, R.string.NM_MF_LogicMode,
                13, R.string.NM_MF_ChatWhitelist,
                14, R.string.NM_MF_ChatBlacklist);
        rows(entries, guid, SCREEN_MESSAGE_MENU_ITEMS, R.drawable.msg_list,
                R.string.NM_MessageMenu, R.string.NM_MM_MessageMenuItems,
                1, R.string.SaveForNotifications,
                2, R.string.Reply,
                3, R.string.SaveToGallery,
                4, R.string.NM_MI_CopyPhoto,
                5, R.string.NM_MI_CopyPhotoAsSticker,
                6, R.string.SaveToDownloads,
                7, R.string.ShareFile,
                8, R.string.NM_MI_ClearFromCache,
                9, R.string.Forward,
                10, R.string.NM_MI_ForwardWoAuthorship,
                11, R.string.AvatarPreviewSearchMessages,
                12, R.string.NM_MI_SaveToSaved,
                13, R.string.ReportChat,
                14, R.string.NM_MI_JSON,
                15, R.string.NM_MI_ForwardWoCaption,
                16, R.string.NM_MI_DownloadSticker,
                17, R.string.AccDescrCustomEmoji,
                18, R.string.NM_MI_Details);

        entries.add(new Entry(guid[0]++, SCREEN_GENERAL, GeneralPreferencesActivity.openSystemRow,
                R.string.NM_SettingsSectionSystemAnimations, R.string.NM_PV_System,
                R.drawable.msg_speed, R.string.NM_Cat_General, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_GENERAL, GeneralPreferencesActivity.openNotificationsRow,
                R.string.NM_SettingsSectionNotificationsStories, R.string.NM_SettingsSummaryNotificationsStories,
                R.drawable.msg_notifications, R.string.NM_Cat_General, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_GENERAL, GeneralPreferencesActivity.openConnectionRow,
                R.string.NM_SettingsSectionConnection, R.string.NM_SettingsSummaryConnection,
                R.drawable.msg_satellite, R.string.NM_Cat_General, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_GENERAL, GeneralPreferencesActivity.openBackupRow,
                R.string.NM_SettingsSectionDataBackup, R.string.NM_SettingsSummaryDataBackup,
                R.drawable.files_storage, R.string.NM_Cat_General, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_APPEARANCE, AppearancePreferencesActivity.openNavigationRow,
                R.string.NM_SettingsSectionNavigationHeader, R.string.NM_PV_Home,
                R.drawable.msg_folders, R.string.NM_Cat_Appearance, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_APPEARANCE, AppearancePreferencesActivity.openInterfaceRow,
                R.string.NM_SettingsSectionInterfaceEffects, R.string.NM_SettingsSummaryInterfaceEffects,
                R.drawable.msg_colors, R.string.NM_Cat_Appearance, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_APPEARANCE, AppearancePreferencesActivity.openChatRow,
                R.string.NM_SettingsSectionChatAppearance, R.string.NM_SettingsSummaryChatView,
                R.drawable.msg_msgbubble3, R.string.NM_Cat_Appearance, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_APPEARANCE, AppearancePreferencesActivity.openAvatarsRow,
                R.string.NM_SettingsSectionAvatarsStickers, R.string.NM_SettingsSummaryAvatarsStickers,
                R.drawable.input_smile, R.string.NM_Cat_Appearance, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openChatListRow,
                R.string.NM_SettingsSectionChatList, R.string.NM_SettingsSummaryChatList,
                R.drawable.msg_folders, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openInputRow,
                R.string.NM_SettingsSectionInputText, R.string.NM_SettingsSummaryInputText,
                R.drawable.msg_edit, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openGesturesRow,
                R.string.NM_SettingsSectionGesturesActions, R.string.NM_SettingsSummaryGesturesActions,
                R.drawable.msg_actions, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openReactionsRow,
                R.string.NM_SettingsSectionReactionsEffects, R.string.NM_SettingsSummaryReactionsEffects,
                R.drawable.msg_reactions, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openMediaRow,
                R.string.NM_Playback, R.string.NM_MediaSummary,
                R.drawable.msg_video, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openNotificationsRow,
                R.string.Notifications, R.string.NM_SettingsSummaryChatNotifications,
                R.drawable.msg_notifications, R.string.NM_ChatsMedia, 0, false, true));
        entries.add(new Entry(guid[0]++, SCREEN_CHATS, ChatsPreferencesActivity.openToolsRow,
                R.string.NM_SettingsSectionTools, R.string.NM_CP_ToolsHint,
                R.drawable.msg_settings, R.string.NM_ChatsMedia, 0, false, true));
        return Collections.unmodifiableList(entries);
    }

    static List<Entry> search(String query) {
        return search(query, UserConfig.selectedAccount);
    }

    private static final int[] CHAT_ACTIONS = {
            R.string.NM_JumpToBeginning, R.string.NM_DeleteAllFromSelf, R.string.SavedMessages,
            R.string.NM_CMS_TelegramBrowser, R.string.NM_AdminActions, R.string.Reactions,
            R.string.ChannelPermissions, R.string.ChannelAdministrators, R.string.ChannelMembers,
            R.string.StatisticsAndBoosts, R.string.EventLog
    };
    private static final int[] SHARE_TARGETS = {
            R.string.RepostToStory, R.string.FilterChats, R.string.FilterGroups,
            R.string.FilterChannels, R.string.FilterBots, R.string.StickersName
    };

    private static void matchMenu(List<Entry> results, Entry menu, int[] labels, String query, int account) {
        if (menu == null || results.contains(menu) || !isAvailable(menu, account)) return;
        for (int label : labels) {
            String name = normalizeForMatching(LocaleController.getString(label));
            if (name.equals(query) || query.length() >= 3 && name.contains(query)) {
                results.add(menu);
                return;
            }
        }
    }

    static List<Entry> search(String query, int account) {
        ArrayList<Entry> result = new ArrayList<>();
        String normalizedQuery = normalizeForMatching(query);
        String[] queryTokens = TextUtils.isEmpty(normalizedQuery)
                ? new String[0] : normalizedQuery.split("\\s+");
        String[] transliteratedTokens = new String[queryTokens.length];
        for (int i = 0; i < queryTokens.length; i++) {
            transliteratedTokens[i] = normalizeForMatching(LocaleController.getInstance().getTranslitString(queryTokens[i]));
        }
        int matchedSections = 0;
        for (Entry entry : ENTRIES) {
            if (!isSearchable(entry, account)) {
                continue;
            }
            if (entry.matches(normalizedQuery, queryTokens, transliteratedTokens, account)) {
                if (entry.section) result.add(matchedSections++, entry);
                else result.add(entry);
            }
        }
        if (!normalizedQuery.isEmpty()) {
            SparseArray<Entry> chats = ROWS.get(SCREEN_CHATS);
            matchMenu(result, chats.get(19), CHAT_ACTIONS, normalizedQuery, account);
            matchMenu(result, chats.get(36), SHARE_TARGETS, normalizedQuery, account);
        }
        return result;
    }

    static List<Entry> entries() {
        return ENTRIES;
    }

    static Entry indexedRow(Object owner, UItem item) {
        int screen = screenFor(owner);
        if (screen == 0 || item.id <= 0) return null;
        if (TextUtils.isEmpty(item.text) && !(screen == SCREEN_CAMERA && item.id == CameraPreferencesActivity.cameraImprovementsRow)) return null;
        Entry entry = findEntry(screen, item);
        return entry != null && entry.itemId == item.id ? entry : null;
    }

    static boolean isSearchable(Entry entry, int account) {
        if (!isAvailable(entry, account)) return false;
        if (entry.screen != SCREEN_MESSAGE_FILTERS || entry.itemId == 0 || entry.titleRes == R.string.NM_MF_Filter) return true;
        return AppConfig.isEnableMsgFilters()
                && (entry.titleRes != R.string.NM_MF_RegexPatterns || AppConfig.isMsgFiltersUseRegex());
    }

    static boolean isAvailable(Entry entry) {
        return isAvailable(entry, UserConfig.selectedAccount);
    }

    static boolean isAvailable(Entry entry, int account) {
        if (entry == null) return false;
        if (entry.screen == ACTION_CHANNEL) return MainPreferencesActivity.channelAvailable();
        if (org.telegram.messenger.BuildConfig.NIMARKO_PLAY &&
                (entry.screen == SCREEN_BYPASS || entry.screen == SCREEN_WHITELIST || entry.screen == ACTION_UPDATES)) return false;
        int id = entry.itemId;
        if (entry.screen == SCREEN_PLUGINS || entry.screen == SCREEN_PLUGIN_SETTINGS) {
            return ClientPlugins.supported();
        }
        if (id == 0) return true;
        switch (entry.screen) {
            case SCREEN_GENERAL:
                if (id == 3) return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
                if (id == 6) return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        && Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM;
                if (id == 18) return AppConfig.notificationReactions;
                if (id == 22) return AppConfig.inAppNotifications;
                break;
            case SCREEN_APPEARANCE:
                if (id == 31 || id == 32) return Build.VERSION.SDK_INT >= 31;
                break;
            case SCREEN_CHATS:
                if (id == 37 || id == 71) return VibrateUtils.hasVibrator();
                break;
            case SCREEN_ROUND_VIDEO:
                if (id == 4 || id == 107) return true;
                if (id == 101) return InstantCameraViewBase.hasTelegramRecorderSettings();
                boolean telegram = InstantCameraViewBase.isCamera2Enabled(account);
                if (id >= 102 && id <= 105) return telegram;
                if (telegram) return false;
                if (id == 3 || id == 24) return CameraXUtils.isCurrentCameraCameraX() || AppConfig.cameraType == AppConfig.CAMERA_2;
                if (id == 17 || id == 18) return true;
                return CameraXUtils.isCurrentCameraCameraX();
            case SCREEN_CAMERA:
                boolean cameraX = CameraXUtils.isCurrentCameraCameraX();
                boolean advanced = cameraX || AppConfig.cameraType == AppConfig.CAMERA_2;
                if (id == 1) return CameraXUtils.useInAppAttachmentCamera();
                if (id == 2) return CameraXUtils.isCameraXSupported();
                if (id == 6 || id == 7 || id == 8 || id >= 11 && id <= 16) return advanced;
                if (id == 23) return !AppConfig.centerCameraControlButtons;
                break;
            case SCREEN_PRIVACY:
                if (id == 16) return org.telegram.messenger.BuildConfig.NIMARKO_PLAY;
                if (id == 6 || id == 11) return AppConfig.askBiometricsToOpenChat;
                if (id == 14) return AppConfig.hideArchiveFromChatsList;
                break;
            case SCREEN_BOTTOM_TABS:
                if (id != 1) return AppConfig.showMainTabs;
                break;
            case SCREEN_MEDIA:
                if (org.telegram.messenger.BuildConfig.NIMARKO_PLAY && id >= 101 && id <= 103) return false;
                if (id == 104) return AppConfig.nimarkoMediaAuto;
                if (id == 101) return AppConfig.nimarkoMediaAuto && !AppConfig.mediaSendChoice;
                if (id == 102 || id == 103) {
                    return AppConfig.nimarkoMediaAuto && !AppConfig.mediaSendChoice && !AppConfig.nimarkoMediaYtAsk;
                }
                break;
            case SCREEN_TEXT_ANIMATION:
                if (id != 200) return AppConfig.nimarkoTextAnim;
                break;
            case SCREEN_BANNERS:
                if (id == 100) return true;
                if (!BannerConfig.enabled) return false;
                String status = BannerController.getInstance().statusString();
                if (id == 102 || id == 104) return "approved".equals(status);
                if (id == 103) return !"approved".equals(status) && !"pending".equals(status) && !"blocked".equals(status);
                if (id == 108) return !"approved".equals(status);
                if (id == 107) {
                    String path = BannerConfig.getLocalBannerPath();
                    return !"approved".equals(status) && path != null && new File(path).exists();
                }
                break;
            case SCREEN_WHITELIST:
                if (id == 302) return true;
                var subscription = app.nimarkogram.messenger.wsbypass.WlAccess.subscription(account);
                return subscription == null || !"maintenance".equals(subscription.status);
            case SCREEN_INFO_CARDS:
                if (id != 100 && id != 103 && id != 104) return InfoCardsConfig.isEnabled();
                break;
            case SCREEN_ADVANCED:
                if (id == 2) return Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q;
                break;
            case SCREEN_MESSAGE_MENU:
                if (id == MessageMenuPreferencesActivity.SETTING_HAPTIC) return VibrateUtils.hasVibrator();
                break;
        }
        return true;
    }

    static void applyDescriptions(Object owner, ArrayList<UItem> items) {
        int screen = screenFor(owner);
        if (screen == 0 || items == null) {
            return;
        }
        if (owner instanceof org.telegram.ui.ActionBar.BaseFragment fragment && (screen == SCREEN_CHATS
                || screen == SCREEN_RECENT || screen == SCREEN_CAMERA)) {
            SettingsLinks.bindControlTitles(fragment, screen, items);
        }
        for (UItem item : items) {
            if (item != null && !TextUtils.isEmpty(item.textValue) && item.instanceOf(SettingsActivity.SettingCell.Factory.class)) {
                SettingsActivity.SettingCell.Factory.allowValueBelowDescription(item);
            }
            if (item == null || TextUtils.isEmpty(item.text) || !TextUtils.isEmpty(item.subtext)) {
                continue;
            }
            Entry entry = findEntry(screen, item);
            if (entry == null || entry.summaryRes == 0) {
                continue;
            }
            CharSequence description = entry.summary();
            if (TextUtils.isEmpty(description)) {
                continue;
            }
            if (item.instanceOf(SettingsActivity.SettingCell.Factory.class)) {
                item.subtext = description;
            } else if (item.viewType == UniversalAdapter.VIEW_TYPE_CHECK) {
                item.viewType = UniversalAdapter.VIEW_TYPE_TEXT_CHECK;
                item.subtext = description;
            } else if (item.viewType == UniversalAdapter.VIEW_TYPE_TEXT_CHECK) {
                item.subtext = description;
            } else if (item.viewType == UniversalAdapter.VIEW_TYPE_RADIO && TextUtils.isEmpty(item.textValue)) {
                item.textValue = description;
            }
        }
    }

    private static Entry findEntry(int screen, UItem item) {
        SparseArray<Entry> rows = ROWS.get(screen);
        if (rows == null) return null;
        Entry direct = rows.get(item.id);
        if (direct != null && (screen == SCREEN_BOTTOM_TABS && item.id == BottomTabsPreferencesActivity.ID_SHOW_SOURCE
                || screen == SCREEN_CAMERA && item.id == CameraPreferencesActivity.cameraImprovementsRow
                || TextUtils.equals(direct.title(), item.text))) return direct;
        if (TextUtils.isEmpty(item.text)) return null;
        for (int i = 0; i < rows.size(); i++) {
            Entry entry = rows.valueAt(i);
            if (TextUtils.equals(entry.title(), item.text)) return entry;
        }
        return null;
    }

    private static int screenFor(Object owner) {
        if (owner instanceof org.telegram.ui.RoundVideoSettingsActivity) return SCREEN_ROUND_VIDEO;
        if (owner instanceof CameraPreferencesActivity) return SCREEN_CAMERA;
        if (owner instanceof GeneralPreferencesActivity) return SCREEN_GENERAL;
        if (owner instanceof AppearancePreferencesActivity) return SCREEN_APPEARANCE;
        if (owner instanceof ChatsPreferencesActivity || owner instanceof MessagesPreferencesActivity) return SCREEN_CHATS;
        if (owner instanceof PrivacyPreferencesActivity) return SCREEN_PRIVACY;
        if (owner instanceof FoldersPreferencesActivity) return SCREEN_FOLDERS;
        if (owner instanceof BottomTabsPreferencesActivity) return SCREEN_BOTTOM_TABS;
        if (owner instanceof MessageMenuPreferencesActivity) return SCREEN_MESSAGE_MENU;
        if (owner instanceof MessageMenuItemsPreferencesActivity) return SCREEN_MESSAGE_MENU_ITEMS;
        if (owner instanceof MediaPreferencesActivity) return SCREEN_MEDIA;
        if (owner instanceof TextAnimPreferencesActivity) return SCREEN_TEXT_ANIMATION;
        if (owner instanceof BannerPreferencesActivity) return SCREEN_BANNERS;
        if (owner instanceof DebugPreferencesActivity) return SCREEN_ADVANCED;
        if (owner instanceof RecentEmojisStickersPreferencesActivity) return SCREEN_RECENT;
        if (ClientRelays.isSettings(owner, false)) return SCREEN_BYPASS;
        if (owner instanceof InfoCardsPreferencesActivity) return SCREEN_INFO_CARDS;
        if (ClientRelays.isSettings(owner, true)) return SCREEN_WHITELIST;
        if (ClientPlugins.infoScreen(owner)) return SCREEN_PLUGIN_SETTINGS;
        return 0;
    }

    private static int fallbackDescriptionRes(int titleRes) {
        if (titleRes == R.string.NM_Filters_Header) return R.string.NM_SettingsSummaryFolders;
        if (titleRes == R.string.NM_MainTabs_Header) return R.string.NM_SettingsSummaryBottomTabs;
        if (titleRes == R.string.NM_ProfileReplyBackground) return R.string.NM_SettingsSummaryMessagesProfiles;
        if (titleRes == R.string.EP_NavigationAnimation) return R.string.NM_SettingsDesc_NavigationAnimation;
        if (titleRes == R.string.NM_PredictiveBackAnimation) return R.string.NM_SettingsDesc_PredictiveBack;
        if (titleRes == R.string.AP_SystemEmoji) return R.string.NM_SettingsDesc_SystemEmoji;
        if (titleRes == R.string.AP_Tablet_Mode) return R.string.NM_SettingsDesc_TabletMode;
        if (titleRes == R.string.NM_ResidentNotification) return R.string.NM_SettingsDesc_ResidentNotification;
        if (titleRes == R.string.NM_NotificationReactionEmoji) return R.string.NM_SettingsDesc_ReactionEmoji;
        if (titleRes == R.string.NM_HideStories) return R.string.NM_HideStories_Desc;
        if (titleRes == R.string.NM_ArchiveStories) return R.string.NM_ArchiveStories_Desc;
        if (titleRes == R.string.EP_DownloadSpeedBoost) return R.string.NM_SettingsDesc_DownloadBoost;
        if (titleRes == R.string.NM_GE_UploadSpeedBoost) return R.string.NM_SettingsDesc_UploadBoost;
        if (titleRes == R.string.EP_SlowNetworkMode) return R.string.NM_SettingsDesc_SlowNetwork;
        if (titleRes == R.string.NM_GEN_LocalPremiumEmoji) return R.string.NM_GEN_LocalPremiumEmoji_Desc;
        if (titleRes == R.string.NM_Config_Export) return R.string.NM_Config_Export_Desc;
        if (titleRes == R.string.NM_Config_Import) return R.string.NM_Config_Import_Desc;
        if (titleRes == R.string.AP_IconReplacements) return R.string.NM_SettingsDesc_IconPack;
        if (titleRes == R.string.NM_SwitchStyle) return R.string.NM_SettingsDesc_SwitchStyle;
        if (titleRes == R.string.AP_DisableDividers) return R.string.NM_SettingsDesc_DisableDividers;
        if (titleRes == R.string.AP_CenterTitle) return R.string.NM_SettingsDesc_CenterTitle;
        if (titleRes == R.string.AP_HideSearchBar) return R.string.NM_SettingsDesc_HideSearchBar;
        if (titleRes == R.string.NM_HideActionBarStatus) return R.string.NM_SettingsDesc_HideHeaderStatus;
        if (titleRes == R.string.NM_CustomTitle) return R.string.NM_SettingsDesc_CustomTitle;
        if (titleRes == R.string.NM_ForceBlur) return R.string.NM_SettingsDesc_ForceBlur;
        if (titleRes == R.string.AP_GlareOnElements) return R.string.AP_GlareOnElementsInfo;
        if (titleRes == R.string.NM_MediaGlow) return R.string.NM_MediaGlow_Desc;
        if (titleRes == R.string.NM_SnowInHeader) return R.string.NM_SnowInHeader_Desc;
        if (titleRes == R.string.NM_SnowflakesInChat) return R.string.NM_SnowflakesInChat_Desc;
        if (titleRes == R.string.NM_TimeOnStick) return R.string.NM_SettingsDesc_StickerTime;
        if (titleRes == R.string.NM_PV_MediaTitle) return R.string.NM_PV_Sizes;
        if (titleRes == R.string.NM_CenterTitleInChat) return R.string.NM_SettingsDesc_CenterChatTitle;
        if (titleRes == R.string.NM_IOSStyleComposer) return R.string.NM_IOSStyleComposer_Desc;
        if (titleRes == R.string.NM_HideBubbleTail) return R.string.NM_HideBubbleTail_Desc;
        if (titleRes == R.string.NM_ForumAvatarsLikeChats) return R.string.NM_ForumAvatarsLikeChats_Desc;
        if (titleRes == R.string.NM_OnlineIndicatorInGroups) return R.string.NM_OnlineIndicatorInGroups_Desc;
        if (titleRes == R.string.NM_UnreadBadgeOnBackButton) return R.string.NM_UnreadBadgeOnBackButton_Desc;
        if (titleRes == R.string.NM_CustomWallpapers) return R.string.NM_CustomWallpapers_Desc;
        if (titleRes == R.string.NM_WeekdayNearDate) return R.string.NM_WeekdayNearDate_Desc;
        if (titleRes == R.string.NM_PV_ChannelTitle) return R.string.NM_PV_ChannelHint;
        if (titleRes == R.string.NM_SortByUnread) return R.string.NM_SettingsDesc_SortUnread;
        if (titleRes == R.string.NM_UnarchiveOnSwipe) return R.string.NM_SettingsDesc_UnarchiveSwipe;
        if (titleRes == R.string.EP_CustomChat) return R.string.EP_CustomChat_Desc;
        if (titleRes == R.string.NM_Slider_RecentEmojisAndStickers) return R.string.NM_CH_RecentEmojisStickers_Desc;
        if (titleRes == R.string.AP_ShowPencilIcon) return R.string.NM_SettingsDesc_PencilIcon;
        if (titleRes == R.string.NM_ForwardMsgDate) return R.string.NM_SettingsDesc_ForwardDate;
        if (titleRes == R.string.NM_HideSendAsChannel) return R.string.NM_HideSendAsChannelDesc;
        if (titleRes == R.string.NM_AutoQuoteReplies) return R.string.NM_AutoQuoteReplies_Desc;
        if (titleRes == R.string.NM_PreReformRussian) return R.string.NM_PreReformRussian_Desc;
        if (titleRes == R.string.NM_LatexRendering) return R.string.NM_LatexRendering_Desc;
        if (titleRes == R.string.NM_DisableSendHints) return R.string.NM_DisableSendHints_Desc;
        if (titleRes == R.string.NM_DoubleTapAction) return R.string.NM_PV_TapHint;
        if (titleRes == R.string.NM_MsgSlideAction) return R.string.NM_PV_SwipeHint;
        if (titleRes == R.string.NM_LeftBottomButtonAction) return R.string.NM_PV_LeftAction;
        if (titleRes == R.string.ForwardWithoutAuthor) return R.string.NM_SettingsDesc_ForwardWithoutAuthor;
        if (titleRes == R.string.NM_DisableSwipeToNext) return R.string.NM_DisableSwipeToNext_Desc;
        if (titleRes == R.string.NM_DeleteForAll) return R.string.NM_DeleteForAll_Desc;
        if (titleRes == R.string.NM_DisableVibration) return R.string.NM_SettingsDesc_MenuVibration;
        if (titleRes == R.string.EP_PhotosSize) return R.string.NM_SettingsDesc_LargePhotos;
        if (titleRes == R.string.NM_PlayVideo) return R.string.NM_PlayVideo_Desc;
        if (titleRes == R.string.NM_AutoPauseVideo) return R.string.NM_AutoPauseVideo_Desc;
        if (titleRes == R.string.NM_MSG_GifSpoilers) return R.string.NM_SettingsDesc_GifSpoilers;
        if (titleRes == R.string.NM_HideKbdOnScroll) return R.string.NM_SettingsDesc_HideKeyboardOnScroll;
        if (titleRes == R.string.NM_VideoSeekDuration) return R.string.NM_SettingsDesc_VideoSeek;
        if (titleRes == R.string.NM_DisableReactionsOverlay) return R.string.NM_DisableReactionsOverlay_Desc;
        if (titleRes == R.string.NM_DisableReactionAnim) return R.string.NM_DisableReactionAnim_Desc;
        if (titleRes == R.string.NM_DisablePremStickAnim) return R.string.NM_PV_EffectHint;
        if (titleRes == R.string.NM_DisablePremStickAutoPlay) return R.string.NM_DisablePremStickAutoPlay_Desc;
        if (titleRes == R.string.NotificationsSound) return R.string.NM_SettingsDesc_NotificationSound;
        if (titleRes == R.string.NM_VibrateInChats) return R.string.NM_SettingsDesc_ChatVibration;
        if (titleRes == R.string.NM_ChatMenuShortcuts) return R.string.NM_SettingsDesc_ChatShortcuts;
        if (titleRes == R.string.NM_PR_HideProxy) return R.string.NM_SettingsDesc_HideProxy;
        if (titleRes == R.string.NM_PR_DeleteAccount) return R.string.NM_SettingsDesc_DeleteAccount;
        if (titleRes == R.string.NM_PR_OpenArchive) return R.string.NM_SettingsDesc_OpenArchive;
        if (titleRes == R.string.NM_PR_LockedChats) return R.string.NM_SettingsDesc_LockedChats;
        if (titleRes == R.string.NM_PR_LockedChatsTtl) return R.string.NM_SettingsDesc_LockedChatsTtl;
        if (titleRes == R.string.NM_PR_HideArchivedStories) return R.string.NM_PR_HideArchivedStories_Desc;
        if (titleRes == R.string.NM_PR_HideArchiveList) return R.string.NM_PR_HideArchiveList_Desc;
        if (titleRes == R.string.NM_PR_AskBioOpenChats) return R.string.NM_PR_AskBioOpenChats_Desc;
        if (titleRes == R.string.NM_PR_AskBioOpenSavedMessages) return R.string.NM_PR_AskBioOpenSavedMessages_Desc;
        if (titleRes == R.string.NM_PR_AskBioOpenEncrypted) return R.string.NM_PR_AskBioOpenEncrypted_Desc;
        if (titleRes == R.string.NM_PR_AskBioOpenArchive) return R.string.NM_PR_AskBioOpenArchive_Desc;
        if (titleRes == R.string.NM_PR_RequireBiometricsToDelete) return R.string.NM_PR_RequireBiometricsToDelete_Desc;
        if (titleRes == R.string.NM_PR_AllowSystemPasscode) return R.string.NM_PR_AllowSystemPasscode_Desc;
        if (titleRes == R.string.NM_PR_TestFingerprint) return R.string.NM_PR_TestFingerprint_Desc;
        if (titleRes == R.string.NM_FO_TabsHideAllChats) return R.string.NM_PV_FolderStart;
        if (titleRes == R.string.NM_FO_TabsNoCounter) return R.string.NM_PV_FolderCount;
        if (titleRes == R.string.NM_FO_TabStyle) return R.string.NM_PV_FolderStyle;
        if (titleRes == R.string.NM_FO_TabStyleStroke) return R.string.NM_FO_TabStyleStroke_Desc;
        if (titleRes == R.string.NM_FO_FolderNameInHeader) return R.string.NM_SettingsDesc_FolderNameHeader;
        if (titleRes == R.string.NM_FO_FoldersAtBottom) return R.string.NM_FO_FoldersAtBottom_Desc;
        if (titleRes == R.string.NM_BT_ShowTabs) return R.string.NM_SettingsDesc_BottomTabs;
        if (titleRes == R.string.NM_BT_ShowTabsTitle) return R.string.NM_SettingsDesc_BottomTabsTitle;
        if (titleRes == R.string.NM_BT_ForceOpenChats) return R.string.NM_MainTabs_ForceOpenChats_Desc;
        if (titleRes == R.string.NM_BT_ShowSearchInTabs) return R.string.NM_BT_ShowSearchInTabs_Desc;
        if (titleRes == R.string.Reset) return R.string.NM_SettingsDesc_ResetTabs;
        if (titleRes == R.string.Emoji) return R.string.NM_SettingsDesc_RecentEmoji;
        if (titleRes == R.string.AccDescrStickers) return R.string.NM_SettingsDesc_RecentStickers;
        if (titleRes == R.string.NM_CP_Appearance) return R.string.NM_CP_AppearanceHint;
        if (titleRes == R.string.NM_CP_Pencil) return R.string.NM_CP_PencilHint;
        if (titleRes == R.string.NM_CP_Original) return R.string.NM_CP_OriginalHint;
        if (titleRes == R.string.NM_CP_Seconds) return R.string.NM_CP_SecondsHint;
        if (titleRes == R.string.NM_CP_Premium) return R.string.NM_CP_PremiumHint;
        if (titleRes == R.string.NM_CP_Colors) return R.string.NM_CP_ColorsHint;
        if (titleRes == R.string.NM_CP_Pattern) return R.string.NM_CP_PatternHint;
        if (titleRes == R.string.NM_MM_MessageMenuItems) return R.string.NM_SettingsDesc_MenuItems;
        if (titleRes == R.string.NM_MP_ShowSeconds) return R.string.NM_MP_ShowSeconds_Desc;
        if (titleRes == R.string.NM_MP_DisablePremiumStatuses) return R.string.NM_MP_DisablePremiumStatuses_Desc;
        if (titleRes == R.string.NM_MP_ReplyBackground) return R.string.NM_MP_ReplyBackground_Desc;
        if (titleRes == R.string.NM_MP_ReplyCustomColors) return R.string.NM_MP_ReplyCustomColors_Desc;
        if (titleRes == R.string.NM_MP_ReplyBackgroundEmoji) return R.string.NM_MP_ReplyBackgroundEmoji_Desc;
        if (titleRes == R.string.NM_MP_ProfileChannelPreview) return R.string.NM_MP_ProfileChannelPreview_Desc;
        if (titleRes == R.string.NM_MP_ShowIdDc) return R.string.NM_MP_ShowIdDc_Desc;
        if (titleRes == R.string.NM_MP_ProfileBirthDatePreview) return R.string.NM_MP_ProfileBirthDatePreview_Desc;
        if (titleRes == R.string.NM_MP_ProfileBusinessPreview) return R.string.NM_MP_ProfileBusinessPreview_Desc;
        if (titleRes == R.string.NM_MP_ProfileBackgroundColor) return R.string.NM_MP_ProfileBackgroundColor_Desc;
        if (titleRes == R.string.NM_MP_ProfileBackgroundEmoji) return R.string.NM_MP_ProfileBackgroundEmoji_Desc;
        if (titleRes == R.string.NM_NM_AutoDownload) return R.string.NM_NM_AutoDownload_Desc;
        if (titleRes == R.string.NM_CAM_ControlsSide) return R.string.NM_PV_Controls;
        if (titleRes == R.string.NM_CameraQuality) return R.string.NM_PV_Capture;
        if (titleRes == R.string.NM_CAM_FpsRange) return R.string.NM_PV_Fps;
        if (titleRes == R.string.RoundVideoCameraResolution) return R.string.NM_PV_Capture;
        if (titleRes == R.string.RoundVideoOutputResolution) return R.string.NM_PV_Output;
        if (titleRes == R.string.RoundVideoBitrate) return R.string.NM_PV_Bitrate;
        if (titleRes == R.string.RoundVideoFrameRate) return R.string.NM_PV_Fps;
        if (titleRes == R.string.NM_MF_Exclusions) return R.string.NM_PV_Exclusions;
        if (titleRes == R.string.NM_MF_LogicMode) return R.string.NM_PV_Logic;
        if (titleRes == R.string.NM_MF_ChatWhitelist) return R.string.NM_PV_Only;
        if (titleRes == R.string.NM_MF_ChatBlacklist) return R.string.NM_PV_Never;
        if (titleRes == R.string.NM_CardsCustom_Create) return R.string.NM_PV_CardNew;
        if (titleRes == R.string.NM_CameraStabilisation) return R.string.NM_CP_Stabilize;
        if (titleRes == R.string.NM_NM_YtAsk) return R.string.NM_CP_AskFormat;
        if (titleRes == R.string.PluginsCompactView) return R.string.NM_CP_PluginsCompact;
        if (titleRes == R.string.NM_MF_Filter) return R.string.NM_MF_Filter_Desc;
        if (titleRes == R.string.NM_MF_Field) return R.string.NM_MF_Field_Desc;
        if (titleRes == R.string.NM_MF_Translit) return R.string.NM_MF_Translit_Desc;
        if (titleRes == R.string.NM_MF_Exact_Words) return R.string.NM_MF_Exact_Words_Desc;
        if (titleRes == R.string.NM_Message_Filtering_Collapse) return R.string.NM_Message_Filtering_Collapse_Desc;
        if (titleRes == R.string.NM_MF_Transparent) return R.string.NM_MF_Transparent_Desc;
        if (titleRes == R.string.NM_MF_UseRegex) return R.string.NM_MF_UseRegex_Desc;
        if (titleRes == R.string.NM_MF_Entities) return R.string.NM_MF_EntitiesDesc;
        if (titleRes == R.string.NM_MF_HideAll) return R.string.NM_MF_HideAllDesc;
        if (titleRes == R.string.NM_MF_RegexPatterns) return R.string.NM_MF_Regex_Desc;
        if (titleRes == R.string.PluginsSafeMode) return R.string.PluginsSafeModeInfo2;
        if (titleRes == R.string.PluginsDisableArt) return R.string.PluginsDisableArtInfo;
        if (titleRes == R.string.NM_TA_Appear) return R.string.NM_TA_Appear_Desc;
        if (titleRes == R.string.NM_TA_Cursor) return R.string.NM_TA_Cursor_Desc;
        if (titleRes == R.string.NM_TA_Delete) return R.string.NM_TA_Delete_Desc;
        if (titleRes == R.string.NM_TA_Spoiler) return R.string.NM_TA_Spoiler_Desc;
        if (titleRes == R.string.NM_BAN_StatusLabel) return R.string.NM_SettingsDesc_BannerStatus;
        if (titleRes == R.string.NM_BAN_ChangeGlobal) return R.string.NM_SettingsDesc_BannerGlobal;
        if (titleRes == R.string.NM_BAN_Attach) return R.string.NM_BAN_SelectHint;
        if (titleRes == R.string.NM_BAN_RefreshStatus) return R.string.NM_SettingsDesc_BannerRefresh;
        if (titleRes == R.string.NM_BAN_PickLocal) return R.string.NM_SettingsDesc_BannerLocal;
        if (titleRes == R.string.NM_BAN_DeleteLocal) return R.string.NM_SettingsDesc_BannerDelete;
        if (titleRes == R.string.NM_BAN_AvatarBanner) return R.string.NM_SettingsDesc_BannerAvatar;
        if (titleRes == R.string.NM_WSB_Enable) return R.string.NM_SettingsDesc_BypassEnable;
        if (titleRes == R.string.NM_WSB_OpenProxySettings) return R.string.NM_SettingsProxySummary;
        if (titleRes == R.string.NM_WSB_VoIP_Enable) return R.string.NM_SettingsDesc_BypassCalls;
        if (titleRes == R.string.NM_WSB_SuspendOnVpn) return R.string.NM_WSB_SuspendOnVpn_Desc;
        if (titleRes == R.string.NM_CARDS_Enable) return R.string.NM_SettingsDesc_CardsEnable;
        if (titleRes == R.string.NM_CARDS_InfiniteScroll) return R.string.NM_SettingsDesc_CardsInfinite;
        if (titleRes == R.string.NM_CARDS_AutoScroll) return R.string.NM_SettingsDesc_CardsAutoScroll;
        if (titleRes == R.string.NM_CARDS_Side) return R.string.NM_SettingsDesc_CardsSide;
        if (titleRes == R.string.NM_DBG_ShowAccounts) return R.string.NM_SettingsDesc_ShowAccounts;
        if (titleRes == R.string.NM_DBG_OldTimeStyle) return R.string.NM_SettingsDesc_OldTime;
        if (titleRes == R.string.NM_DBG_ReplacePunctuation) return R.string.NM_SettingsDesc_ReplacePunctuation;
        if (titleRes == R.string.NM_DBG_EditTextFix) return R.string.NM_SettingsDesc_EditTextFix;
        if (titleRes == R.string.NM_DBG_AudioSource) return R.string.NM_SettingsDesc_AudioSource;
        if (titleRes == R.string.NM_DBG_HideVideoTimestamp) return R.string.NM_SettingsDesc_HideVideoTimestamp;
        if (titleRes == R.string.NM_DBG_SendMaxQuality) return R.string.NM_SettingsDesc_MaxVideoQuality;
        if (titleRes == R.string.NM_DBG_ShowRPCErrors) return R.string.NM_SettingsDesc_RpcErrors;
        if (titleRes == R.string.NM_DBG_JacksonJSONProvider) return R.string.NM_SettingsDesc_JsonProvider;
        if (titleRes == R.string.NM_MessageMenuItems) return R.string.NM_SettingsDesc_MenuItems;
        if (titleRes == R.string.NM_Menu_Reorder) return R.string.NM_SettingsDesc_MenuOrder;
        if (titleRes == R.string.NM_MessageMenu) return R.string.NM_CP_MenuHint;
        if (titleRes == R.string.NM_Message_Filtering) return R.string.NM_SettingsSummaryMessageFilters;
        if (titleRes == R.string.SaveForNotifications) return R.string.NM_PV_Ringtone;
        if (titleRes == R.string.Reply) return R.string.NM_PV_Reply;
        if (titleRes == R.string.SaveToGallery) return R.string.NM_PV_Gallery;
        if (titleRes == R.string.NM_MI_CopyPhoto) return R.string.NM_PV_CopyPhoto;
        if (titleRes == R.string.NM_MI_CopyPhotoAsSticker) return R.string.NM_PV_AsSticker;
        if (titleRes == R.string.SaveToDownloads) return R.string.NM_PV_Download;
        if (titleRes == R.string.ShareFile) return R.string.NM_PV_Share;
        if (titleRes == R.string.NM_MI_ClearFromCache) return R.string.NM_PV_Clear;
        if (titleRes == R.string.Forward) return R.string.NM_PV_Forward;
        if (titleRes == R.string.NM_MI_ForwardWoAuthorship) return R.string.NM_PV_WithoutName;
        if (titleRes == R.string.AvatarPreviewSearchMessages) return R.string.NM_PV_History;
        if (titleRes == R.string.NM_MI_SaveToSaved) return R.string.NM_PV_Saved;
        if (titleRes == R.string.ReportChat) return R.string.NM_PV_Report;
        if (titleRes == R.string.NM_MI_JSON) return R.string.NM_PV_Json;
        if (titleRes == R.string.NM_MI_ForwardWoCaption) return R.string.NM_PV_NoCaption;
        if (titleRes == R.string.NM_MI_DownloadSticker) return R.string.NM_PV_StickerFile;
        if (titleRes == R.string.AccDescrCustomEmoji) return R.string.NM_PV_CustomEmoji;
        if (titleRes == R.string.NM_MI_Details) return R.string.NM_PV_Details;
        return 0;
    }

    private static void page(List<Entry> entries, int[] guid, int screen, int titleRes, int summaryRes, int iconRes) {
        int parent = switch (screen) {
            case SCREEN_CAMERA, SCREEN_MEDIA -> R.string.NM_ChatsMedia;
            case SCREEN_BANNERS, SCREEN_TEXT_ANIMATION -> R.string.NM_Cat_Appearance;
            case SCREEN_ADVANCED, ACTION_UPDATES, ACTION_RESTART, ACTION_SOURCE -> R.string.NM_About;
            default -> 0;
        };
        entries.add(new Entry(guid[0]++, screen, 0, titleRes, summaryRes, iconRes,
                R.string.Settings, parent, parent == 0 && screen != ACTION_CHANNEL));
    }

    private static void pageRow(List<Entry> entries, int[] guid, int screen, int titleRes, int iconRes,
                                int pathFirstRes, int pathSecondRes) {
        entries.add(new Entry(guid[0]++, screen, 0, titleRes, 0, iconRes,
                pathFirstRes, pathSecondRes, false));
    }

    private static void rows(List<Entry> entries, int[] guid, int screen, int iconRes,
                             int pathFirstRes, int pathSecondRes, int... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            row(entries, guid, screen, pairs[i], pairs[i + 1], 0, iconRes, pathFirstRes, pathSecondRes);
        }
    }

    private static void row(List<Entry> entries, int[] guid, int screen, int itemId, int titleRes,
                            int summaryRes, int iconRes, int pathFirstRes, int pathSecondRes) {
        entries.add(new Entry(guid[0]++, screen, itemId, titleRes, summaryRes, iconRes,
                pathFirstRes, pathSecondRes, false));
    }

    static String normalize(String value) {
        if (value == null) return "";
        String source = Normalizer.normalize(value, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replace('ё', 'е');
        StringBuilder result = new StringBuilder(source.length());
        boolean space = false;
        for (int i = 0; i < source.length();) {
            int codePoint = source.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.getType(codePoint) == Character.FORMAT) continue;
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                space = result.length() > 0;
            } else {
                if (space) result.append(' ');
                result.appendCodePoint(codePoint);
                space = false;
            }
        }
        return result.toString();
    }

    static String normalizeForMatching(String value) {
        String source = normalize(value);
        StringBuilder folded = null;
        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            boolean omit = (c >= '\u064B' && c <= '\u0652') || c == '\u0670'
                    || (c == '\u0307' && i > 0 && source.charAt(i - 1) == 'i');
            char mapped = c == '\u2018' || c == '\u2019' || c == '\u02BB' || c == '\u02BC' ? '\'' : c;
            if (folded == null && (omit || mapped != c)) {
                folded = new StringBuilder(source.length()).append(source, 0, i);
            }
            if (folded != null && !omit) {
                folded.append(mapped);
            }
        }
        return folded == null ? source : folded.toString().trim();
    }

    private SettingsSearchIndex() {
    }
}
