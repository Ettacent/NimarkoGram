/* Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.preferences;

import android.os.Build;

import org.telegram.messenger.R;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.ui.MainTabsManager;
import app.nimarkogram.messenger.banners.BannerConfig;
import app.nimarkogram.messenger.infocards.InfoCardsConfig;

import java.util.ArrayList;
import java.util.List;

final class ChangedSwitches {
    private ChangedSwitches() {}

    static List<SettingsSearchIndex.Entry> collect(int account) {
        ArrayList<SettingsSearchIndex.Entry> result = new ArrayList<>();
        for (SettingsSearchIndex.Entry entry : SettingsSearchIndex.entries()) {
            if (!entry.section && entry.itemId != 0 && differs(entry.titleRes, account)
                    && SettingsSearchIndex.isSearchable(entry, account)) {
                result.add(entry);
            }
        }
        return result;
    }

    private static boolean differs(int title, int account) {
        if (title == R.string.NM_PredictiveBackAnimation) return !AppConfig.predictiveBack;
        if (title == R.string.AP_SystemEmoji) return AppConfig.systemEmoji;
        if (title == R.string.NM_SilenceNonContacts) return AppConfig.silenceNonContacts;
        if (title == R.string.NM_InAppNotifications) return !AppConfig.inAppNotifications;
        if (title == R.string.NM_ResidentNotification) return AppConfig.residentNotification;
        if (title == R.string.NM_NotificationReactions) return !AppConfig.notificationReactions;
        if (title == R.string.NM_HideStories) return AppConfig.hideStories;
        if (title == R.string.NM_GE_UploadSpeedBoost) return AppConfig.uploadSpeedBoost;
        if (title == R.string.EP_SlowNetworkMode) return AppConfig.slowNetworkMode;
        if (title == R.string.AP_DisableDividers) return !AppConfig.disableDividers;
        if (title == R.string.AP_CenterTitle) return !AppConfig.centerTitle;
        if (title == R.string.AP_HideSearchBar) return !AppConfig.hideSearchBar;
        if (title == R.string.NM_SnowInHeader) return AppConfig.drawSnowInActionBar;
        if (title == R.string.NM_IOSStyleComposer) return !AppConfig.iosStyleComposer;
        if (title == R.string.NM_HideBubbleTail) return AppConfig.hideBubbleTail;
        if (title == R.string.NM_OnlineIndicatorInGroups) return !AppConfig.onlineIndicatorInGroups;
        if (title == R.string.NM_ForceBlur) return AppConfig.forceBlur;
        if (title == R.string.AP_GlareOnElements) return !AppConfig.glareOnElements;
        if (title == R.string.NM_MediaGlow) return AppConfig.mediaGlow;
        if (title == R.string.NM_EnhancedGlassBlur) return AppConfig.enhancedGlassBlur;
        if (title == R.string.NM_MotionBlur) return AppConfig.motionBlur;
        if (title == R.string.NM_ForumAvatarsLikeChats) return AppConfig.forumAvatarsLikeChats;
        if (title == R.string.NM_TimeOnStick) return AppConfig.hideStickerTime;
        if (title == R.string.NM_HideActionBarStatus) return AppConfig.hideActionBarStatus;
        if (title == R.string.NM_CenterTitleInChat) return !AppConfig.centerChatTitle;
        if (title == R.string.NM_UnreadBadgeOnBackButton) return AppConfig.unreadBadgeOnBackButton;
        if (title == R.string.NM_CustomWallpapers) return !AppConfig.customWallpapers;
        if (title == R.string.NM_SnowflakesInChat) return AppConfig.drawSnowInChat;
        if (title == R.string.NM_PV_ChannelTitle) return AppConfig.hideMuteUnmuteButton;
        if (title == R.string.NM_WeekdayNearDate) return AppConfig.weekdayNearDate;
        if (title == R.string.NM_SortByUnread) return AppConfig.sortByUnread;
        if (title == R.string.NM_UnarchiveOnSwipe) return AppConfig.unarchiveOnSwipe;
        if (title == R.string.EP_CustomChat) return AppConfig.customChatForSavedMessages;
        if (title == R.string.NM_GEN_LocalPremiumEmoji) return !AppConfig.localPremiumEmojis;
        if (title == R.string.NM_HideSendAsChannel) return AppConfig.hideSendAsChannel;
        if (title == R.string.NM_AutoQuoteReplies) return AppConfig.autoQuoteReplies;
        if (title == R.string.NM_PreReformRussian) return AppConfig.preReformRussian;
        if (title == R.string.NM_LatexRendering) return !AppConfig.latexRenderingEnabled;
        if (title == R.string.NM_DisableSendHints) return !AppConfig.disableSendHints;
        if (title == R.string.NM_DictationInsteadOfVoice) return !AppConfig.dictationInsteadOfVoice;
        if (title == R.string.ForwardWithoutAuthor) return AppConfig.forwardWithoutAuthor;
        if (title == R.string.NM_DisableSwipeToNext) return AppConfig.disableSwipeToNext;
        if (title == R.string.NM_DeleteForAll) return AppConfig.deleteForAll;
        if (title == R.string.NM_DisableVibration) return AppConfig.disableVibration;
        if (title == R.string.EP_PhotosSize) return AppConfig.largePhotos != AppConfig.DEFAULT_PHOTO_AND_REPLY_EFFECTS;
        if (title == R.string.NM_PlayVideo) return AppConfig.playVideoOnVolume;
        if (title == R.string.NM_AutoPauseVideo) return AppConfig.autoPauseVideo;
        if (title == R.string.NM_MSG_GifSpoilers) return AppConfig.gifSpoilers;
        if (title == R.string.NM_DisableReactionsOverlay) return AppConfig.disableReactionsOverlay;
        if (title == R.string.NM_DisableReactionAnim) return AppConfig.disableReactionAnim;
        if (title == R.string.NM_DisablePremStickAnim) return AppConfig.disablePremStickAnim;
        if (title == R.string.NM_DisablePremStickAutoPlay) return AppConfig.disablePremStickAutoPlay;
        if (title == R.string.NM_CenterCameraControlButtons) return !AppConfig.centerCameraControlButtons;
        if (title == R.string.NM_CAM_MultiMicrophone) return AppConfig.cameraXMultiMicrophone;
        if (title == R.string.NimarkoDisableVMAutoplay) return AppConfig.disableVoiceMessagesAutoNext;
        if (title == R.string.NM_DocViewerTitle) return !AppConfig.documentViewer;
        if (title == R.string.NM_CAM_SmoothModules) return AppConfig.smoothCameraModuleTransitions;
        if (title == R.string.NM_CAM_RoundZoomScale) return !AppConfig.roundZoomScale;
        if (title == R.string.NM_CAM_RoundVideoTapFocus) return AppConfig.roundVideoTapFocus;
        if (title == R.string.NM_CameraDualCamera) return AppConfig.useDualCamera;
        if (title == R.string.NM_CameraUW) return !AppConfig.startFromUltraWideCam;
        if (title == R.string.NM_CameraStabilisation) return AppConfig.cameraStabilisation;
        if (title == R.string.NM_CAM_OpticalStabilization) return !AppConfig.cameraOpticalStabilization;
        if (title == R.string.NM_CAM_ContinuousFocus) return !AppConfig.cameraContinuousFocus;
        if (title == R.string.NM_Camera_NoiseReduction) return !AppConfig.cameraNoiseReduction;
        if (title == R.string.NM_Camera_FaceDetection) return AppConfig.cameraFaceDetection;
        if (title == R.string.NM_Camera_UseHighRange) return !AppConfig.cameraXUseHighRange;
        if (title == R.string.NM_PR_HideProxy) return !AppConfig.hideProxySponsor;
        if (title == R.string.NM_PR_HideArchivedStories) return AppConfig.hideArchivedStories;
        if (title == R.string.NM_PR_HideArchiveList) return AppConfig.hideArchiveFromChatsList;
        if (title == R.string.NM_PR_AskBioOpenChats) return AppConfig.askBiometricsToOpenChat;
        if (title == R.string.NM_PR_AskBioOpenSavedMessages) return AppConfig.askBiometricsToOpenSavedMessages;
        if (title == R.string.NM_PR_AskBioOpenEncrypted) return AppConfig.askBiometricsToOpenEncrypted;
        if (title == R.string.NM_PR_AskBioOpenArchive) return AppConfig.askBiometricsToOpenArchive;
        if (title == R.string.NM_PR_RequireBiometricsToDelete) return AppConfig.askPasscodeBeforeDelete;
        if (title == R.string.NM_PR_AllowSystemPasscode) return AppConfig.allowSystemPasscode;
        if (title == R.string.NM_FO_TabsHideAllChats) return AppConfig.tabsHideAllChats;
        if (title == R.string.NM_FO_TabsNoCounter) return AppConfig.tabsNoUnread;
        if (title == R.string.NM_FO_TabStyleStroke) return AppConfig.tabStyleStroke;
        if (title == R.string.NM_FO_FolderNameInHeader) return AppConfig.folderNameInHeader;
        if (title == R.string.NM_FO_FoldersAtBottom) return AppConfig.foldersAtBottom;
        if (title == R.string.NM_Feed_Title) return org.telegram.messenger.UserConfig.isValidAccount(account)
                && MainTabsManager.INSTANCE.isFeedEnabled(account);
        if (title == R.string.NM_BT_SourceNavigation) return org.telegram.messenger.UserConfig.isValidAccount(account)
                && !MainTabsManager.INSTANCE.isSourceTabEnabled(account);
        if (title == R.string.NM_BT_ShowTabs) return !AppConfig.showMainTabs;
        if (title == R.string.NM_BT_ShowTabsTitle) return AppConfig.showMainTabsTitle;
        if (title == R.string.NM_BT_ForceOpenChats) return AppConfig.mainTabsForceOpenChats;
        if (title == R.string.NM_BT_ShowSearchInTabs) return AppConfig.showSearchInTabs;
        if (title == R.string.PluginsEngine) return AppConfig.pluginsEngine;
        if (title == R.string.PluginsCompactView) return AppConfig.pluginsCompactView;
        if (title == R.string.PluginsSafeMode) return AppConfig.pluginsSafeMode;
        if (title == R.string.PluginsDisableArt) return AppConfig.pluginsDisableArtOpts;
        if (title == R.string.NM_CP_Seconds) return AppConfig.showSeconds;
        if (title == R.string.NM_CP_Pencil) return !AppConfig.showPencilIcon;
        if (title == R.string.NM_CP_Original) return !AppConfig.msgForwardDate;
        if (title == R.string.NM_MP_ReplyBackground) return AppConfig.replyBackground != AppConfig.DEFAULT_PHOTO_AND_REPLY_EFFECTS;
        if (title == R.string.NM_CP_Colors) return AppConfig.replyCustomColors != AppConfig.DEFAULT_PHOTO_AND_REPLY_EFFECTS;
        if (title == R.string.NM_CP_Pattern) return AppConfig.replyBackgroundEmoji != AppConfig.DEFAULT_PHOTO_AND_REPLY_EFFECTS;
        if (title == R.string.NM_MP_ProfileChannelPreview) return !AppConfig.profileChannelPreview;
        if (title == R.string.NM_MP_ShowIdDc) return AppConfig.showIDDC;
        if (title == R.string.NM_MP_ProfileBirthDatePreview) return !AppConfig.profileBirthDatePreview;
        if (title == R.string.NM_MP_ProfileBusinessPreview) return !AppConfig.profileBusinessPreview;
        if (title == R.string.NM_CP_Premium) return AppConfig.disablePremiumStatuses;
        if (title == R.string.NM_MP_ProfileBackgroundColor) return !AppConfig.profileBackgroundColor;
        if (title == R.string.NM_MP_ProfileBackgroundEmoji) return !AppConfig.profileBackgroundEmoji;
        if (title == R.string.NM_NM_AutoDownload) return !AppConfig.nimarkoMediaAuto;
        if (title == R.string.NM_NM_YtAsk) return !AppConfig.nimarkoMediaYtAsk;
        if (title == R.string.NM_MediaSendChoiceSetting) return !AppConfig.mediaSendChoice;
        if (title == R.string.NM_TA_Master) return !AppConfig.nimarkoTextAnim;
        if (title == R.string.NM_TA_Appear) return !AppConfig.nimarkoTextAnimAppear;
        if (title == R.string.NM_TA_Cursor) return !AppConfig.nimarkoTextAnimCursor;
        if (title == R.string.NM_TA_Delete) return !AppConfig.nimarkoTextAnimDelete;
        if (title == R.string.NM_TA_Spoiler) return AppConfig.nimarkoTextAnimSpoiler;
        if (title == R.string.NM_BAN_Enable) return BannerConfig.enabled;
        if (title == R.string.NM_BAN_AvatarBanner) return BannerConfig.useAvatar;
        if (title == R.string.NM_BAN_LiteMode) return BannerConfig.liteMode;
        if (title == R.string.NM_CARDS_Enable) return InfoCardsConfig.isEnabled();
        if (title == R.string.NM_CARDS_InfiniteScroll) return !InfoCardsConfig.isInfiniteScrolling();
        if (title == R.string.NM_CARDS_AutoScroll) return InfoCardsConfig.isAutoScroll();
        if (title == R.string.NM_DBG_ShowAccounts) return !AppConfig.showAccounts;
        if (title == R.string.NM_DBG_OldTimeStyle) return AppConfig.oldTimeStyle;
        if (title == R.string.NM_DBG_ReplacePunctuation) return !AppConfig.replacePunctuationMarks;
        if (title == R.string.NM_DBG_EditTextFix) return AppConfig.editTextSuggestionsFix;
        if (title == R.string.NM_DBG_HideVideoTimestamp) return !AppConfig.hideVideoTimestamp;
        if (title == R.string.NM_DBG_SendMaxQuality) return !AppConfig.sendVideosAtMaxQuality;
        if (title == R.string.NM_DBG_ShowRPCErrors) return AppConfig.showRPCErrors;
        if (title == R.string.NM_DBG_JacksonJSONProvider) return AppConfig.jacksonJSON_Provider != (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O);
        if (title == R.string.NM_CP_Modern) return AppConfig.telegramPlusMessageMenu;
        if (title == R.string.NM_CP_Compact) return AppConfig.msgMenuItemsCompactView;
        if (title == R.string.NM_Menu_Haptic) return !AppConfig.messageMenuHaptic;
        if (title == R.string.NM_MF_Filter) return AppConfig.enableMsgFilters;
        if (title == R.string.NM_MF_Translit) return AppConfig.msgFiltersDetectTranslit;
        if (title == R.string.NM_MF_Exact_Words) return AppConfig.msgFiltersMatchExactWord;
        if (title == R.string.NM_MF_Entities) return AppConfig.msgFiltersDetectEntities;
        if (title == R.string.NM_MF_HideAll) return AppConfig.msgFiltersHideAll;
        if (title == R.string.NM_Message_Filtering_Collapse) return AppConfig.msgFiltersCollapseAutomatically;
        if (title == R.string.NM_MF_Transparent) return AppConfig.msgFilterTransparentMsg;
        if (title == R.string.NM_MF_UseRegex) return AppConfig.msgFiltersUseRegex;
        if (title == R.string.SaveForNotifications) return !AppConfig.showSaveForNotifications;
        if (title == R.string.Reply) return !AppConfig.showReply;
        if (title == R.string.SaveToGallery) return !AppConfig.showSaveToGallery;
        if (title == R.string.NM_MI_CopyPhoto) return AppConfig.showCopyPhoto;
        if (title == R.string.NM_MI_CopyPhotoAsSticker) return AppConfig.showCopyPhotoAsSticker;
        if (title == R.string.SaveToDownloads) return !AppConfig.showSaveToDownloads;
        if (title == R.string.ShareFile) return !AppConfig.showShare;
        if (title == R.string.NM_MI_ClearFromCache) return AppConfig.showClearFromCache;
        if (title == R.string.Forward) return AppConfig.showForward;
        if (title == R.string.NM_MI_ForwardWoAuthorship) return AppConfig.showForwardWoAuthorship;
        if (title == R.string.AvatarPreviewSearchMessages) return !AppConfig.showViewHistory;
        if (title == R.string.NM_MI_SaveToSaved) return AppConfig.showSaveMessage;
        if (title == R.string.ReportChat) return !AppConfig.showReport;
        if (title == R.string.NM_MI_JSON) return AppConfig.showJSON;
        if (title == R.string.NM_MI_ForwardWoCaption) return AppConfig.showForwardWoCaption;
        if (title == R.string.NM_MI_DownloadSticker) return AppConfig.showDownloadSticker;
        if (title == R.string.AccDescrCustomEmoji) return AppConfig.showGetCustomReactions;
        if (title == R.string.NM_MI_Details) return AppConfig.showDetails;
        return false;
    }
}
