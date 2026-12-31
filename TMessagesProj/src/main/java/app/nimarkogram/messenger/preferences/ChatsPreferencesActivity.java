/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import org.telegram.tlgen.*;
import org.telegram.messenger.NotificationCenter;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.AudioRecorderSettingsActivity;
import org.telegram.ui.SettingsActivity;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.IconBackgroundColors;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

import app.nimarkogram.messenger.ui.MessageMenuTelegramPlus;
import app.nimarkogram.messenger.preferences.components.PremiumEffectPreview;
import app.nimarkogram.messenger.preferences.components.DialogOrderPreview;
import app.nimarkogram.messenger.preferences.components.ReactionsPreview;
import app.nimarkogram.messenger.preferences.components.InputExamples;
import app.nimarkogram.messenger.preferences.components.GifSpoilerPreview;
import app.nimarkogram.messenger.preferences.components.MediaFramePreview;
import app.nimarkogram.messenger.preferences.components.GesturePreview;
import app.nimarkogram.messenger.preferences.components.PreviewLayout;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.chats.ChatHelper2;
import app.nimarkogram.messenger.utils.VibrateUtils;
import app.nimarkogram.messenger.preferences.helpers.AlertDialogSwitchers;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.preferences.helpers.SettingsHelper;

public class ChatsPreferencesActivity extends UniversalPreferencesActivity {

    private static final int PAGE_OVERVIEW = 0;
    private static final int PAGE_CHAT_LIST = 1;
    private static final int PAGE_INPUT = 2;
    private static final int PAGE_GESTURES = 3;
    private static final int PAGE_MEDIA = 4;
    private static final int PAGE_REACTIONS = 5;
    private static final int PAGE_NOTIFICATIONS = 6;
    private static final int PAGE_TOOLS = 7;

    private PremiumEffectPreview effectPreview;
    private DialogOrderPreview orderPreview;
    private InputExamples inputExamples;
    private GifSpoilerPreview gifPreview;
    private MediaFramePreview seekPreview;
    private GesturePreview gesturePreview;
    private ReactionsPreview reactionsPreview;

    static final int openChatListRow = 1_001;
    static final int localPremiumEmojisRow = 43;
    static final int noiseSuppressionRow = 58;
    static final int openInputRow = 1_002;
    static final int openGesturesRow = 1_003;
    static final int openMediaRow = 1_004;
    static final int openReactionsRow = 1_005;
    static final int openNotificationsRow = 1_006;
    static final int openToolsRow = 1_007;

    private final int page;

    private static final int sortByUnreadRow = 1, unarchiveOnSwipeRow = 2, forwardWithoutAuthorRow = 3,
            customChatRow = 4, recentEmojisStickersRow = 5;

    private static final int sendAsChannelButtonRow = 17, chatMenuShortcutsRow = 19;

    private static final int doubleTapRow = 30, slideActionRow = 31, leftBottomBtnRow = 32, autoQuoteRow = 33,
            disableSwipeToNextRow = 34, deleteForAllRow = 35, directShareRow = 36, disableVibrationRow = 37,
            hideKbdSliderRow = 38, preReformRussianRow = 39, latexRenderingRow = 40,
            disableSendHintsRow = 41, dictationInsteadOfVoiceRow = 42;

    private static final int largePhotosRow = 50, playVideoOnVolumeBtnRow = 51, autoPauseVideoRow = 52,
            gifSpoilersRow = 53, videoSeekSliderRow = 54, multiMicrophoneRow = 55, disableVoiceAutoNextRow = 56,
            documentViewerRow = 57;

    private static final int reactionsOverlayRow = 60, reactionAnimationRow = 61, premStickAnimRow = 62,
            premStickAutoplayRow = 63;

    private static final int notificationSoundRow = 70, vibrateInChatsRow = 71;

    static final int messageMenuRow = 80, messageAppearanceRow = 82;
    static final int chatAppearanceRow = 83;
    static final int messageFilterRow = 81;

    public ChatsPreferencesActivity() {
        this(PAGE_OVERVIEW);
    }

    private ChatsPreferencesActivity(int page) {
        this.page = page;
    }

    public static ChatsPreferencesActivity forSetting(int itemId) {
        int targetPage = switch (itemId) {
            case openChatListRow -> PAGE_CHAT_LIST;
            case openInputRow -> PAGE_INPUT;
            case openGesturesRow -> PAGE_GESTURES;
            case openMediaRow -> PAGE_MEDIA;
            case openReactionsRow -> PAGE_REACTIONS;
            case openNotificationsRow -> PAGE_NOTIFICATIONS;
            case openToolsRow -> PAGE_TOOLS;
            case sortByUnreadRow, unarchiveOnSwipeRow, customChatRow -> PAGE_CHAT_LIST;
            case recentEmojisStickersRow, sendAsChannelButtonRow,
                    autoQuoteRow, hideKbdSliderRow, preReformRussianRow, latexRenderingRow,
                    disableSendHintsRow, dictationInsteadOfVoiceRow, localPremiumEmojisRow -> PAGE_INPUT;
            case doubleTapRow, slideActionRow, leftBottomBtnRow, forwardWithoutAuthorRow,
                    disableSwipeToNextRow, deleteForAllRow, disableVibrationRow -> PAGE_GESTURES;
            case largePhotosRow, playVideoOnVolumeBtnRow, autoPauseVideoRow,
                    gifSpoilersRow, videoSeekSliderRow, multiMicrophoneRow, disableVoiceAutoNextRow, documentViewerRow, noiseSuppressionRow -> PAGE_MEDIA;
            case reactionsOverlayRow, reactionAnimationRow, premStickAnimRow,
                    premStickAutoplayRow -> PAGE_REACTIONS;
            case notificationSoundRow, vibrateInChatsRow -> PAGE_NOTIFICATIONS;
            case chatMenuShortcutsRow, directShareRow, messageFilterRow -> PAGE_TOOLS;
            default -> PAGE_OVERVIEW;
        };
        return new ChatsPreferencesActivity(targetPage);
    }

    @Override
    protected CharSequence getTitle() {
        return switch (page) {
            case PAGE_CHAT_LIST -> getString(R.string.NM_SettingsSectionChatList);
            case PAGE_INPUT -> getString(R.string.NM_SettingsSectionInputText);
            case PAGE_GESTURES -> getString(R.string.NM_SettingsSectionGesturesActions);
            case PAGE_MEDIA -> getString(R.string.NM_Playback);
            case PAGE_REACTIONS -> getString(R.string.NM_SettingsSectionReactionsEffects);
            case PAGE_NOTIFICATIONS -> getString(R.string.Notifications);
            case PAGE_TOOLS -> getString(R.string.NM_SettingsSectionTools);
            default -> getString(R.string.NM_ChatsMedia);
        };
    }

    @Override
    public View createView(Context context) {
        effectPreview = null;
        orderPreview = null;
        reactionsPreview = null;
        inputExamples = null;
        gifPreview = null;
        seekPreview = null;
        gesturePreview = null;
        setMD3(true);
        android.widget.FrameLayout root = (android.widget.FrameLayout) super.createView(context);
        if (page == PAGE_GESTURES) {
            gesturePreview = new GesturePreview(context, this, getDoubleTapActionValue(), getSlideActionValue());
            gesturePreview.setChooseLeftAction(() -> showLeftBottomButtonSelector(this::refreshGestures));
            PreviewLayout.attach(root, listView, gesturePreview);
        }
        return root;
    }

    @Override public void onResume() {
        super.onResume();
        if (page == PAGE_MEDIA && listView != null && listView.adapter != null) listView.adapter.update(false);
        if (inputExamples != null) inputExamples.refresh(false);
        if (gifPreview != null) gifPreview.refresh(false);
        if (seekPreview != null) seekPreview.refresh(false);
        if (effectPreview != null) effectPreview.refresh(true);
        if (orderPreview != null) orderPreview.refresh(false);
        if (gesturePreview != null) {
            gesturePreview.refresh(getDoubleTapActionValue(), getSlideActionValue(), false);
            if (listView != null && listView.adapter != null) listView.adapter.update(false);
        }
        if (reactionsPreview != null) reactionsPreview.refresh(false);
    }

    @Override public void onPause() {
        if (effectPreview != null) effectPreview.refresh(false);
        if (seekPreview != null) seekPreview.refresh(false);
        if (gesturePreview != null) gesturePreview.onPause();
        if (reactionsPreview != null) reactionsPreview.stopEffects();
        super.onPause();
    }

    @Override
    public void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        switch (page) {
            case PAGE_CHAT_LIST -> {
                if (orderPreview == null) orderPreview = new DialogOrderPreview(getContext(), this);
                items.add(UItem.asCustom(orderPreview));
                items.add(UItem.asShadow(null));
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionDisplay)));
                fillChatList(items);
                items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryChatList)));
            }
            case PAGE_INPUT -> fillInputPage(items);
            case PAGE_GESTURES -> fillGesturesPage(items);
            case PAGE_MEDIA -> {
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionMediaPlayback)));
                fillMedia(items);
            }
            case PAGE_REACTIONS -> {
                if (reactionsPreview == null) reactionsPreview = new ReactionsPreview(getContext(), this);
                items.add(UItem.asCustom(reactionsPreview));
                items.add(UItem.asHeader(getString(R.string.Reactions)));
                fillReactions(items);
                items.add(UItem.asShadow(!AppConfig.disablePremStickAnim && AppConfig.disablePremStickAutoPlay
                        && MessageMenuTelegramPlus.shouldAnimate() ? getString(R.string.NM_PV_StickerHint) : null));
            }
            case PAGE_NOTIFICATIONS -> {
                items.add(UItem.asHeader(getString(R.string.Notifications)));
                fillNotifications(items);
                items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryChatNotifications)));
            }
            case PAGE_TOOLS -> {
                items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionTools)));
                fillTools(items);
            }
            default -> fillOverview(items);
        }
    }

    public static final int CAMERA_LINK = 1101;
    public static final int DOWNLOAD_LINK = 1102;

    private void fillOverview(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.NM_MessagesGroup)));
        items.add(asSettingsLink(messageAppearanceRow, IconBackgroundColors.BLUE,
                R.drawable.msg_msgbubble3, getString(R.string.NM_ProfileReplyBackground),
                getString(R.string.NM_SettingsSummaryMessagesProfiles)));
        items.add(asSettingsLink(messageMenuRow, IconBackgroundColors.PURPLE,
                R.drawable.msg_list, getString(R.string.NM_MessageMenu),
                getString(R.string.NM_CP_MenuHint)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.NM_Cat_Chats)));
        items.add(asSettingsLink(openChatListRow, IconBackgroundColors.BLUE,
                R.drawable.msg_folders, getString(R.string.NM_SettingsSectionChatList),
                getString(R.string.NM_SettingsSummaryChatList)));
        items.add(asSettingsLink(openInputRow, IconBackgroundColors.PURPLE,
                R.drawable.msg_edit, getString(R.string.NM_SettingsSectionInputText),
                getString(R.string.NM_SettingsSummaryInputText)));
        items.add(asSettingsLink(openGesturesRow, IconBackgroundColors.CYAN,
                R.drawable.msg_actions, getString(R.string.NM_SettingsSectionGesturesActions),
                getString(R.string.NM_SettingsSummaryGesturesActions)));
        items.add(asSettingsLink(openReactionsRow, IconBackgroundColors.GREEN,
                R.drawable.msg_reactions, getString(R.string.NM_SettingsSectionReactionsEffects),
                getString(R.string.NM_SettingsSummaryReactionsEffects)));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.NM_MediaGroup)));
        items.add(MainPreferencesActivity.category(this, CAMERA_LINK, IconBackgroundColors.CYAN,
                R.drawable.camera_solar, R.string.NM_Cat_Camera, R.string.NM_CameraSummary, "nimarko_camera"));
        items.add(MainPreferencesActivity.category(this, DOWNLOAD_LINK, IconBackgroundColors.BLUE_DEEP,
                R.drawable.msg_download_solar, R.string.NM_DownloadMedia, R.string.NM_SettingsSummaryMedia, "nimarko_media"));
        items.add(asSettingsLink(openMediaRow, IconBackgroundColors.ORANGE,
                R.drawable.msg_video, getString(R.string.NM_Playback), getString(R.string.NM_MediaSummary)));
        items.add(UItem.asShadow(null));

        items.add(asSettingsLink(openNotificationsRow, IconBackgroundColors.BLUE_DEEP,
                R.drawable.msg_notifications, getString(R.string.Notifications),
                getString(R.string.NM_SettingsSummaryChatNotifications)));
        items.add(asSettingsLink(openToolsRow, IconBackgroundColors.ORANGE_DEEP,
                R.drawable.msg_settings, getString(R.string.NM_SettingsSectionTools),
                getString(R.string.NM_CP_ToolsHint)));
        items.add(UItem.asShadow(null));
    }

    private void fillInputPage(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionInterfaceInput)));
        items.add(asSettingsLink(recentEmojisStickersRow, IconBackgroundColors.PURPLE,
                R.drawable.msg_recent, getString(R.string.NM_Slider_RecentEmojisAndStickers),
                getString(R.string.NM_CH_RecentEmojisStickers_Desc)));
        items.add(SettingsHelper.asSwitchCG(localPremiumEmojisRow,
                        getString(R.string.NM_GEN_LocalPremiumEmoji),
                        getString(R.string.NM_GEN_LocalPremiumEmoji_Desc))
                .setChecked(AppConfig.localPremiumEmojis));
        items.add(SettingsHelper.asSwitchCG(sendAsChannelButtonRow,
                        getString(R.string.NM_HideSendAsChannel),
                        getString(R.string.NM_HideSendAsChannelDesc))
                .setChecked(AppConfig.hideSendAsChannel));
        items.add(SettingsHelper.asSwitchCG(dictationInsteadOfVoiceRow,
                        getString(R.string.NM_DictationInsteadOfVoice),
                        getString(R.string.NM_DictationInsteadOfVoiceDesc))
                .setChecked(AppConfig.dictationInsteadOfVoice));
        items.add(SettingsHelper.asSwitchCG(disableSendHintsRow,
                        getString(R.string.NM_DisableSendHints),
                        getString(R.string.NM_DisableSendHints_Desc))
                .setChecked(AppConfig.disableSendHints));
        items.add(UItem.asHeader(getString(R.string.NM_HideKbdOnScroll)));
        items.add(UItem.asIntSlideView(1, 0, AppConfig.hideKeyboardOnScrollIntensity, 10,
                val -> val == 0 ? getString(R.string.VibrationDisabled) : String.valueOf(val),
                AppConfig::setHideKeyboardOnScrollIntensity).setId(hideKbdSliderRow));
        items.add(UItem.asShadow(getString(R.string.NM_SettingsDesc_HideKeyboardOnScroll)));

        if (inputExamples == null) inputExamples = new InputExamples(getContext(), this);
        items.add(UItem.asCustom(inputExamples));
        items.add(UItem.asHeader(getString(R.string.NM_MessagesGroup)));
        items.add(SettingsHelper.asSwitchCG(autoQuoteRow,
                        getString(R.string.NM_AutoQuoteReplies),
                        getString(R.string.NM_AutoQuoteReplies_Desc))
                .setChecked(AppConfig.autoQuoteReplies));
        items.add(SettingsHelper.asSwitchCG(preReformRussianRow,
                        getString(R.string.NM_PreReformRussian),
                        getString(R.string.NM_PreReformRussian_Desc))
                .setChecked(AppConfig.preReformRussian));
        items.add(SettingsHelper.asSwitchCG(latexRenderingRow,
                        getString(R.string.NM_LatexRendering),
                        getString(R.string.NM_LatexRendering_Desc))
                .setChecked(AppConfig.latexRenderingEnabled));
        items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryInputText)));
    }

    private void fillGesturesPage(ArrayList<UItem> items) {
        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionGesturesActions)));
        items.add(asSettingsValue(doubleTapRow, IconBackgroundColors.BLUE,
                R.drawable.msg_actions, getString(R.string.NM_DoubleTapAction), getDoubleTapActionValue()));
        items.add(asSettingsValue(slideActionRow, IconBackgroundColors.CYAN,
                R.drawable.msg_forward, getString(R.string.NM_MsgSlideAction), getSlideActionValue()));
        items.add(asSettingsValue(leftBottomBtnRow, IconBackgroundColors.ORANGE,
                R.drawable.msg_replace, getString(R.string.NM_LeftBottomButtonAction), getLeftBottomButtonValue()));
        items.add(SettingsHelper.asSwitchCG(disableSwipeToNextRow,
                        getString(R.string.NM_DisableSwipeToNext),
                        getString(R.string.NM_DisableSwipeToNext_Desc))
                .setChecked(AppConfig.disableSwipeToNext));
        if (VibrateUtils.hasVibrator()) {
            items.add(SettingsHelper.asSwitchCG(disableVibrationRow, getString(R.string.NM_DisableVibration))
                    .setChecked(AppConfig.disableVibration));
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.NM_SettingsSectionActions)));
        items.add(SettingsHelper.asSwitchCG(forwardWithoutAuthorRow, getString(R.string.ForwardWithoutAuthor))
                .setChecked(AppConfig.forwardWithoutAuthor));
        items.add(SettingsHelper.asSwitchCG(deleteForAllRow,
                        getString(R.string.NM_DeleteForAll),
                        getString(R.string.NM_DeleteForAll_Desc))
                .setChecked(AppConfig.deleteForAll));
        items.add(UItem.asShadow(getString(R.string.NM_SettingsSummaryGesturesActions)));
    }

    private void fillChatList(ArrayList<UItem> items) {
        items.add(SettingsHelper.asSwitchCG(sortByUnreadRow, getString(R.string.NM_SortByUnread))
                .setChecked(AppConfig.sortByUnread));
        items.add(SettingsHelper.asSwitchCG(unarchiveOnSwipeRow, getString(R.string.NM_UnarchiveOnSwipe))
                .setChecked(AppConfig.unarchiveOnSwipe));
        items.add(SettingsHelper.asSwitchCG(customChatRow,
                        getString(R.string.EP_CustomChat),
                        getString(R.string.EP_CustomChat_Desc))
                .setChecked(AppConfig.customChatForSavedMessages));
        if (AppConfig.customChatForSavedMessages) {
            items.add(SettingsHelper.asCustomWithBackground(createUserCell()));
        }
    }

    private void fillMedia(ArrayList<UItem> items) {
        items.add(SettingsHelper.asSwitchCG(documentViewerRow,
                        getString(R.string.NM_DocViewerTitle), getString(R.string.NM_DocViewerDescription))
                .setChecked(AppConfig.documentViewer));
        items.add(SettingsHelper.asSwitchCG(disableVoiceAutoNextRow,
                        getString(R.string.NimarkoDisableVMAutoplay),
                        getString(R.string.NM_DisableVoiceAutoNext_Desc))
                .setChecked(AppConfig.disableVoiceMessagesAutoNext));
        items.add(SettingsHelper.asSwitchCG(largePhotosRow, getString(R.string.EP_PhotosSize))
                .setChecked(AppConfig.largePhotos));
        items.add(SettingsHelper.asSwitchCG(playVideoOnVolumeBtnRow,
                        getString(R.string.NM_PlayVideo),
                        getString(R.string.NM_PlayVideo_Desc))
                .setChecked(AppConfig.playVideoOnVolume));
        items.add(SettingsHelper.asSwitchCG(autoPauseVideoRow,
                        getString(R.string.NM_AutoPauseVideo),
                        getString(R.string.NM_AutoPauseVideo_Desc))
                .setChecked(AppConfig.autoPauseVideo));
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.AudioRecorderGeneral)));
        items.add(SettingsHelper.asSwitchCG(multiMicrophoneRow,
                        getString(R.string.NM_CAM_MultiMicrophone), getString(R.string.NM_CAM_MultiMicrophoneDesc))
                .setChecked(AppConfig.cameraXMultiMicrophone));
        items.add(SettingsActivity.SettingCell.Factory.of(noiseSuppressionRow, 0, 0, 0,
                getString(R.string.AudioRecorderNoiseSuppression), getString(R.string.AudioRecorderGeneralInfo),
                AudioRecorderSettingsActivity.noiseSuppressionLabel()));
        items.add(UItem.asShadow(null));
        if (gifPreview == null) gifPreview = new GifSpoilerPreview(getContext(), this, this::updateItemsAfterToggle);
        items.add(UItem.asCustom(gifPreview));
        items.add(SettingsHelper.asSwitchCG(gifSpoilersRow, getString(R.string.NM_MSG_GifSpoilers))
                .setChecked(AppConfig.gifSpoilers));
        items.add(UItem.asShadow(gifPreview.isClickable() ? getString(R.string.NM_PV_TapSpoiler) : null));
        if (seekPreview == null) seekPreview = new MediaFramePreview(getContext(), this, true);
        items.add(UItem.asCustom(seekPreview));
        items.add(UItem.asHeader(getString(R.string.NM_VideoSeekDuration)));
        UItem step = UItem.asIntSlideView(1, 0, AppConfig.videoSeekDuration, 25,
                val -> val == 0 ? getString(R.string.NM_WSB_Status_Off) : String.valueOf(val), null)
                .setId(videoSeekSliderRow);
        boolean[] dragging = {false};
        MediaFramePreview sample = seekPreview;
        step.intCallback = value -> {
            step.intValue = value;
            AppConfig.setVideoSeekDuration(value);
            sample.refresh(true);
            if (listView != null && listView.adapter != null) {
                UItem current = listView.adapter.findItem(videoSeekSliderRow);
                if (current != null) current.intValue = value;
            }
            if (!dragging[0]) updateSeekHint();
        };
        ((org.telegram.ui.Cells.SlideIntChooseView.Options) step.object).onPressed = pressed -> {
            dragging[0] = pressed;
            sample.setSeeking(pressed);
            if (!pressed) updateSeekHint();
        };
        items.add(step);
        items.add(UItem.asShadow(seekHint()));
    }

    private CharSequence seekHint() {
        return AppConfig.videoSeekDuration > 0 ? getString(R.string.NM_PV_Seek) : null;
    }

    private void updateSeekHint() {
        if (listView == null || listView.adapter == null) return;
        for (int i = 0; i + 1 < listView.adapter.getItemCount(); i++) {
            if (listView.adapter.getItem(i).id != videoSeekSliderRow) continue;
            UItem hint = listView.adapter.getItem(i + 1);
            CharSequence next = seekHint();
            if (hint.viewType == UniversalAdapter.VIEW_TYPE_SHADOW && !android.text.TextUtils.equals(next, hint.text)) {
                hint.text = next;
                listView.adapter.notifyItemChanged(i + 1);
            }
            return;
        }
    }

    private void fillReactions(ArrayList<UItem> items) {
        items.add(SettingsHelper.asSwitchCG(reactionsOverlayRow,
                        getString(R.string.NM_DisableReactionsOverlay),
                        getString(R.string.NM_DisableReactionsOverlay_Desc))
                .setChecked(AppConfig.disableReactionsOverlay));
        items.add(SettingsHelper.asSwitchCG(reactionAnimationRow,
                        getString(R.string.NM_DisableReactionAnim),
                        getString(R.string.NM_DisableReactionAnim_Desc))
                .setChecked(AppConfig.disableReactionAnim));
        items.add(UItem.asShadow(!AppConfig.disableReactionAnim && MessageMenuTelegramPlus.shouldAnimate()
                ? getString(R.string.NM_PV_ReactionHint) : null));
        if (effectPreview == null) effectPreview = new PremiumEffectPreview(getContext(), this);
        items.add(UItem.asCustom(effectPreview));
        items.add(UItem.asHeader(getString(R.string.PremiumPreviewStickers)));
        items.add(SettingsHelper.asSwitchCG(premStickAnimRow,
                        getString(R.string.NM_DisablePremStickAnim),
                        getString(R.string.NM_PV_EffectHint))
                .setChecked(AppConfig.disablePremStickAnim));
        items.add(SettingsHelper.asSwitchCG(premStickAutoplayRow,
                        getString(R.string.NM_DisablePremStickAutoPlay),
                        getString(R.string.NM_DisablePremStickAutoPlay_Desc))
                .setChecked(AppConfig.disablePremStickAutoPlay));
    }

    private void fillNotifications(ArrayList<UItem> items) {
        items.add(asSettingsValue(notificationSoundRow, IconBackgroundColors.BLUE,
                R.drawable.msg_notifications, getString(R.string.NotificationsSound), getNotificationSoundValue()));
        if (VibrateUtils.hasVibrator()) {
            items.add(asSettingsValue(vibrateInChatsRow, IconBackgroundColors.PURPLE,
                    R.drawable.msg_noise_on, getString(R.string.NM_VibrateInChats), getVibrationValue()));
        }
    }

    private void fillTools(ArrayList<UItem> items) {
        items.add(asSettingsLink(chatMenuShortcutsRow, IconBackgroundColors.ORANGE,
                R.drawable.msg_work, getString(R.string.NM_ChatMenuShortcuts)));
        items.add(asSettingsLink(directShareRow, IconBackgroundColors.GREEN,
                R.drawable.msg_share, getString(R.string.DirectShare), getString(R.string.DirectShareInfo)));
        items.add(asSettingsLink(messageFilterRow, IconBackgroundColors.RED,
                R.drawable.msg_search, getString(R.string.NM_Message_Filtering),
                getString(R.string.NM_SettingsSummaryMessageFilters)));
        items.add(UItem.asShadow(null));
    }

    @Override
    public void onClick(UItem item, View view, int position, float x, float y) {
        final int id = item.id;
        if (id == CAMERA_LINK) {
            presentFragment(new CameraPreferencesActivity());
            return;
        } else if (id == DOWNLOAD_LINK) {
            presentFragment(new MediaPreferencesActivity());
            return;
        }
        if (id == openChatListRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_CHAT_LIST));
            return;
        } else if (id == openInputRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_INPUT));
            return;
        } else if (id == openGesturesRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_GESTURES));
            return;
        } else if (id == openMediaRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_MEDIA));
            return;
        } else if (id == openReactionsRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_REACTIONS));
            return;
        } else if (id == openNotificationsRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_NOTIFICATIONS));
            return;
        } else if (id == openToolsRow) {
            presentFragment(new ChatsPreferencesActivity(PAGE_TOOLS));
            return;
        }

        if (id == sortByUnreadRow) {
            AppConfig.toggleSortByUnread();
            SettingsHelper.updateCheckState(item, view, AppConfig.sortByUnread);
            if (orderPreview != null) orderPreview.refresh(true);
            MessagesController.getInstance(currentAccount).sortDialogs(null);
            getNotificationCenter().postNotificationName(NotificationCenter.dialogsNeedReload);
        } else if (id == unarchiveOnSwipeRow) {
            AppConfig.toggleUnarchiveOnSwipe();
            SettingsHelper.updateCheckState(item, view, AppConfig.unarchiveOnSwipe);
        } else if (id == forwardWithoutAuthorRow) {
            AppConfig.toggleForwardWithoutAuthor();
            SettingsHelper.updateCheckState(item, view, AppConfig.forwardWithoutAuthor);
        } else if (id == customChatRow) {
            AppConfig.toggleCustomChatForSavedMessages();
            SettingsHelper.updateCheckState(item, view, AppConfig.customChatForSavedMessages);
            updateItemsAfterToggle();
        } else if (id == recentEmojisStickersRow) {
            AlertDialogSwitchers.showRecentEmojisAndStickers(this);
        } else if (id == localPremiumEmojisRow) {
            AppConfig.toggleLocalPremiumEmojis();
            SettingsHelper.updateCheckState(item, view, AppConfig.localPremiumEmojis);
        } else if (id == dictationInsteadOfVoiceRow) {
            AppConfig.toggleDictationInsteadOfVoice();
            SettingsHelper.updateCheckState(item, view, AppConfig.dictationInsteadOfVoice);
        } else if (id == disableSendHintsRow) {
            AppConfig.toggleDisableSendHints();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableSendHints);

        } else if (id == sendAsChannelButtonRow) {
            AppConfig.toggleHideSendAsChannel();
            SettingsHelper.updateCheckState(item, view, AppConfig.hideSendAsChannel);
        } else if (id == chatMenuShortcutsRow) {
            showChatMenuItemsConfigurator(this);

        } else if (id == doubleTapRow) {
            showDoubleTapSelector(this::refreshGestures);
        } else if (id == slideActionRow) {
            showSlideActionSelector(this::refreshGestures);
        } else if (id == leftBottomBtnRow) {
            showLeftBottomButtonSelector(this::refreshGestures);
        } else if (id == autoQuoteRow) {
            AppConfig.toggleAutoQuoteReplies();
            SettingsHelper.updateCheckState(item, view, AppConfig.autoQuoteReplies);
            if (inputExamples != null) inputExamples.refresh(true);
        } else if (id == preReformRussianRow) {
            AppConfig.togglePreReformRussian();
            SettingsHelper.updateCheckState(item, view, AppConfig.preReformRussian);
            if (inputExamples != null) inputExamples.refresh(true);
        } else if (id == latexRenderingRow) {
            AppConfig.toggleLatexRendering();
            SettingsHelper.updateCheckState(item, view, AppConfig.latexRenderingEnabled);
            if (inputExamples != null) inputExamples.refresh(true);
            if (getParentLayout() != null) {
                getParentLayout().rebuildAllFragmentViews(false, false);
            }
        } else if (id == disableSwipeToNextRow) {
            AppConfig.toggleDisableSwipeToNext();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableSwipeToNext);
        } else if (id == deleteForAllRow) {
            AppConfig.toggleDeleteForAll();
            SettingsHelper.updateCheckState(item, view, AppConfig.deleteForAll);
        } else if (id == directShareRow) {
            showDirectShareConfigurator(this);
        } else if (id == disableVibrationRow) {
            AppConfig.toggleDisableVibration();
            VibrateUtils.refreshHaptics(view);
            SettingsHelper.updateCheckState(item, view, AppConfig.disableVibration);

        } else if (id == documentViewerRow) {
            AppConfig.toggleDocumentViewer();
            SettingsHelper.updateCheckState(item, view, AppConfig.documentViewer);
        } else if (id == disableVoiceAutoNextRow) {
            AppConfig.toggleDisableVoiceMessagesAutoNext();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableVoiceMessagesAutoNext);
        } else if (id == noiseSuppressionRow) {
            AudioRecorderSettingsActivity.showNoiseSuppressionChoice(this, this::updateItemsAfterToggle);
        } else if (id == multiMicrophoneRow) {
            AppConfig.toggleCameraXMultiMicrophone();
            SettingsHelper.updateCheckState(item, view, AppConfig.cameraXMultiMicrophone);
        } else if (id == largePhotosRow) {
            AppConfig.toggleLargePhotos();
            SettingsHelper.updateCheckState(item, view, AppConfig.largePhotos);
        } else if (id == playVideoOnVolumeBtnRow) {
            AppConfig.togglePlayVideoOnVolume();
            SettingsHelper.updateCheckState(item, view, AppConfig.playVideoOnVolume);
        } else if (id == autoPauseVideoRow) {
            AppConfig.toggleAutoPauseVideo();
            SettingsHelper.updateCheckState(item, view, AppConfig.autoPauseVideo);
        } else if (id == gifSpoilersRow) {
            AppConfig.toggleGifSpoilers();
            SettingsHelper.updateCheckState(item, view, AppConfig.gifSpoilers);
            if (gifPreview != null) gifPreview.refresh(true);
            updateItemsAfterToggle();

        } else if (id == reactionsOverlayRow) {
            AppConfig.toggleDisableReactionsOverlay();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableReactionsOverlay);
            if (reactionsPreview != null) reactionsPreview.refresh(true);
            updateItemsAfterToggle();
        } else if (id == reactionAnimationRow) {
            AppConfig.toggleDisableReactionAnim();
            SettingsHelper.updateCheckState(item, view, AppConfig.disableReactionAnim);
            if (reactionsPreview != null) reactionsPreview.refresh(true);
            updateItemsAfterToggle();
        } else if (id == premStickAnimRow) {
            AppConfig.toggleDisablePremStickAnim();
            SettingsHelper.updateCheckState(item, view, AppConfig.disablePremStickAnim);
            if (effectPreview != null) effectPreview.refresh(true);
            updateItemsAfterToggle();
        } else if (id == premStickAutoplayRow) {
            AppConfig.toggleDisablePremStickAutoPlay();
            SettingsHelper.updateCheckState(item, view, AppConfig.disablePremStickAutoPlay);
            if (effectPreview != null) effectPreview.refresh(true);
            updateItemsAfterToggle();

        } else if (id == notificationSoundRow) {
            showNotificationSoundSelector(() -> {
                updateItemsAfterToggle();
                int sel = AppConfig.notificationSound;
                if (sel != AppConfig.NOTIF_SOUND_DISABLE) {
                    int tone = (sel == AppConfig.NOTIF_SOUND_IOS) ? R.raw.sound_in_ios : R.raw.sound_in;
                    try {
                        MediaPlayer mp = MediaPlayer.create(getContext(), tone);
                        if (mp != null) {
                            mp.setOnCompletionListener(MediaPlayer::release);
                            mp.start();
                        }
                    } catch (Exception ignored) {}
                }
            });
        } else if (id == vibrateInChatsRow) {
            showVibrationSelector(() -> {
                try {
                    VibrateUtils.vibrateForChatMode(AppConfig.vibrateInChats);
                } catch (Exception ignored) {}
                updateItemsAfterToggle();
            });

        } else if (id == messageAppearanceRow) {
            presentFragment(new MessagesAndProfilesPreferencesActivity());
        } else if (id == messageMenuRow) {
            presentFragment(new MessageMenuPreferencesActivity());
        } else if (id == messageFilterRow) {
            presentFragment(new MessageFiltersPreferencesActivity());
        }
    }

    @Override
    public boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return SettingsLinks.share(this, item, view);
    }

    private int savedTargetGeneration;

    private UserCell createUserCell() {
        UserCell userCell = new UserCell(getContext(), 14, 0, false, true, getResourceProvider());

        userCell.addButton.setText(getString(R.string.Edit));
        userCell.addButton.setOnClickListener(view1 -> {
            final int account = currentAccount;
            final long ownerUid = getUserConfig().getClientUserId();
            if (ownerUid <= 0 || isFinished || isRemovingFromStack()
                    || UserConfig.selectedAccount != account || !AppConfig.customChatForSavedMessages) return;
            final int generation = ++savedTargetGeneration;
            final int login = getUserConfig().loginTime;
            final long session = app.nimarkogram.messenger.notifications.InAppNotifications.session(account);
            final long previous = AppConfig.getCustomSavedMessagesDialogId(account);
            Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putBoolean("cgPrefs", true);
            args.putBoolean("allowGlobalSearch", false);
            args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
            args.putBoolean("resetDelegate", false);
            args.putBoolean("closeFragment", true);
            DialogsActivity fragment = new DialogsActivity(args);
            fragment.setDelegate((fragment1, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
                if (isFinished || isRemovingFromStack() || generation != savedTargetGeneration
                        || fragment1 != fragment || fragment.isFinished || fragment.isRemovingFromStack()
                        || currentAccount != account || UserConfig.selectedAccount != account
                        || fragment.getCurrentAccount() != account || getUserConfig().loginTime != login
                        || !app.nimarkogram.messenger.notifications.InAppNotifications.isCurrent(account, ownerUid, session)
                        || !AppConfig.customChatForSavedMessages || previous != AppConfig.getCustomSavedMessagesDialogId(account)
                        || dids == null || dids.size() != 1 || dids.get(0) == null || dids.get(0).topicId != 0) {
                    return false;
                }
                long target = dids.get(0).dialogId;
                if (!org.telegram.messenger.DialogObject.isUserDialog(target)
                        && !org.telegram.messenger.DialogObject.isChatDialog(target)) return false;
                if (!AppConfig.setCustomSavedMessagesDialogId(account, ownerUid, target)) return false;
                savedTargetGeneration++;
                fragment.finishFragment(true);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    View avatar = userCell.avatarImageView;
                    int[] loc = new int[2];
                    avatar.getLocationOnScreen(loc);
                    float cx = loc[0] + avatar.getWidth() / 2f;
                    float cy = loc[1] + avatar.getHeight() / 2f;
                    LaunchActivity.makeRipple(cx, cy, 5f);
                }
                if (listView != null && listView.adapter != null) listView.adapter.update(false);
                return true;
            });
            presentFragment(fragment);
        });

        long chatId = AppConfig.getCustomSavedMessagesDialogId(currentAccount);
        TLGen_Chat chat = MessagesController.getInstance(currentAccount).getChat(-chatId);
        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(chatId);

        StringBuilder status = new StringBuilder();
        status.append(getString(R.string.EP_CustomChat_Selected_Title));
        status.append(' ').append("\"").append(getString(R.string.SavedMessages)).append("\".");

        if (chatId == 0 || chatId == getUserConfig().getClientUserId()) {
            userCell.setSelfAsSavedMessages(true);
            userCell.setData(getUserConfig().getCurrentUser(), getString(R.string.SavedMessages), "", 0);
        } else if (chat != null && !org.telegram.messenger.ChatObject.isNotInChat(chat)) {
            userCell.setData(chat, chat.title, status, 0);
        } else if (!UserObject.isDeleted(user)) {
            userCell.setData(user, UserObject.getUserName(user), status, 0);
        } else {
            userCell.setData(null, getString(R.string.DialogNotAvailable), status, 0);
        }
        return userCell;
    }

    private void refreshGestures() {
        if (gesturePreview != null) gesturePreview.refresh(getDoubleTapActionValue(), getSlideActionValue(), true);
        updateItemsAfterToggle();
    }

    private String getDoubleTapActionValue() {
        return switch (AppConfig.doubletapaction) {
            case AppConfig.DOUBLE_TAP_ACTION_REACTION -> getString(R.string.Reactions);
            case AppConfig.DOUBLE_TAP_ACTION_REPLY -> getString(R.string.Reply);
            case AppConfig.DOUBLE_TAP_ACTION_SAVE -> getString(R.string.NM_ToSaved);
            case AppConfig.DOUBLE_TAP_ACTION_EDIT -> getString(R.string.Edit);
            case AppConfig.DOUBLE_TAP_ACTION_EDIT_OR_REACTION -> getString(R.string.NM_DoubleTap_EditOrReact);
            case AppConfig.DOUBLE_TAP_ACTION_TRANSLATE -> getString(R.string.TranslateMessage);
            default -> getString(R.string.Disable);
        };
    }

    private void showDoubleTapSelector(Runnable runnable) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();
        keys.add(getString(R.string.Disable)); values.add(AppConfig.DOUBLE_TAP_ACTION_NONE);
        keys.add(getString(R.string.Reactions)); values.add(AppConfig.DOUBLE_TAP_ACTION_REACTION);
        keys.add(getString(R.string.Reply)); values.add(AppConfig.DOUBLE_TAP_ACTION_REPLY);
        keys.add(getString(R.string.NM_ToSaved)); values.add(AppConfig.DOUBLE_TAP_ACTION_SAVE);
        keys.add(getString(R.string.Edit)); values.add(AppConfig.DOUBLE_TAP_ACTION_EDIT);
        keys.add(getString(R.string.TranslateMessage)); values.add(AppConfig.DOUBLE_TAP_ACTION_TRANSLATE);
        keys.add(getString(R.string.NM_DoubleTap_EditOrReact)); values.add(AppConfig.DOUBLE_TAP_ACTION_EDIT_OR_REACTION);
        PopupHelper.show(keys, getString(R.string.NM_DoubleTapAction), values.indexOf(AppConfig.doubletapaction), getContext(), i -> {
            AppConfig.setDoubleTapAction(values.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private String getSlideActionValue() {
        return switch (AppConfig.messageslideaction) {
            case AppConfig.MESSAGE_SLIDE_ACTION_SAVE -> getString(R.string.NM_ToSaved);
            case AppConfig.MESSAGE_SLIDE_ACTION_TRANSLATE -> getString(R.string.TranslateMessage);
            case AppConfig.MESSAGE_SLIDE_ACTION_DIRECT_SHARE -> getString(R.string.DirectShare);
            default -> getString(R.string.Reply);
        };
    }

    private void showSlideActionSelector(Runnable runnable) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();
        keys.add(getString(R.string.Reply)); values.add(AppConfig.MESSAGE_SLIDE_ACTION_REPLY);
        keys.add(getString(R.string.NM_ToSaved)); values.add(AppConfig.MESSAGE_SLIDE_ACTION_SAVE);
        keys.add(getString(R.string.TranslateMessage)); values.add(AppConfig.MESSAGE_SLIDE_ACTION_TRANSLATE);
        keys.add(getString(R.string.DirectShare)); values.add(AppConfig.MESSAGE_SLIDE_ACTION_DIRECT_SHARE);
        PopupHelper.show(keys, getString(R.string.NM_MsgSlideAction), values.indexOf(AppConfig.messageslideaction), getContext(), i -> {
            AppConfig.setMessageSlideAction(values.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private String getLeftBottomButtonValue() {
        return switch (AppConfig.actionsBarLeftButton) {
            case AppConfig.ACTIONS_LEFT_SAVE_MESSAGE -> getString(R.string.NM_ToSaved);
            case AppConfig.ACTIONS_LEFT_DIRECT_SHARE -> getString(R.string.DirectShare);
            case AppConfig.ACTIONS_LEFT_FORWARD_WO_AUTHORSHIP -> getString(R.string.Forward) + " " + getString(R.string.NM_Without_Authorship);
            case AppConfig.ACTIONS_LEFT_REPLY -> getString(R.string.Reply);
            default -> getString(R.string.Reply);
        };
    }

    private void showLeftBottomButtonSelector(Runnable runnable) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();
        keys.add(getString(R.string.Forward) + " " + getString(R.string.NM_Without_Authorship)); values.add(AppConfig.ACTIONS_LEFT_FORWARD_WO_AUTHORSHIP);
        keys.add(getString(R.string.Reply)); values.add(AppConfig.ACTIONS_LEFT_REPLY);
        keys.add(getString(R.string.NM_ToSaved)); values.add(AppConfig.ACTIONS_LEFT_SAVE_MESSAGE);
        keys.add(getString(R.string.DirectShare)); values.add(AppConfig.ACTIONS_LEFT_DIRECT_SHARE);
        PopupHelper.show(keys, getString(R.string.NM_LeftBottomButtonAction), values.indexOf(AppConfig.actionsBarLeftButton), getContext(), i -> {
            AppConfig.setActionsBarLeftButton(values.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private void showDirectShareConfigurator(BaseFragment fragment) {
        List<MenuItemConfig> menuItems = Arrays.asList(
                new MenuItemConfig(getString(R.string.RepostToStory), R.drawable.large_repost_story,
                        () -> AppConfig.shareDrawStoryButton, () -> AppConfig.toggleShareDrawStoryButton(), true, false),
                new MenuItemConfig(getString(R.string.FilterChats), 0,
                        () -> AppConfig.usersDrawShareButton, () -> AppConfig.toggleUsersDrawShareButton(), false, false),
                new MenuItemConfig(getString(R.string.FilterGroups), 0,
                        () -> AppConfig.supergroupsDrawShareButton, () -> AppConfig.toggleSupergroupsDrawShareButton(), false, false),
                new MenuItemConfig(getString(R.string.FilterChannels), 0,
                        () -> AppConfig.channelsDrawShareButton, () -> AppConfig.toggleChannelsDrawShareButton(), false, false),
                new MenuItemConfig(getString(R.string.FilterBots), 0,
                        () -> AppConfig.botsDrawShareButton, () -> AppConfig.toggleBotsDrawShareButton(), false, false),
                new MenuItemConfig(getString(R.string.StickersName), 0,
                        () -> AppConfig.stickersDrawShareButton, () -> AppConfig.toggleStickersDrawShareButton(), false, false)
        );
        handleMenuAlert(getString(R.string.DirectShare), menuItems, fragment);
    }

    public static void showChatMenuItemsConfigurator(BaseFragment fragment) {
        List<MenuItemConfig> menuItems = Arrays.asList(
                new MenuItemConfig(getString(R.string.NM_JumpToBeginning), R.drawable.msg_go_up,
                        () -> AppConfig.chatShortcutJumpToBegin, () -> AppConfig.toggleChatShortcutJumpToBegin(), false, false),
                new MenuItemConfig(getString(R.string.NM_DeleteAllFromSelf), R.drawable.msg_delete,
                        () -> AppConfig.shortcutDeleteAll, () -> AppConfig.toggleShortcutDeleteAll(), false, false),
                new MenuItemConfig(getString(R.string.SavedMessages), R.drawable.msg_saved,
                        () -> AppConfig.chatShortcutSavedMessages, () -> AppConfig.toggleChatShortcutSavedMessages(), false, false),
                new MenuItemConfig(getString(R.string.NM_CMS_TelegramBrowser), R.drawable.msg_language,
                        () -> AppConfig.shortcutBrowser, () -> AppConfig.toggleShortcutBrowser(), true, false),
                new MenuItemConfig(getString(R.string.NM_AdminActions), R.drawable.msg_admins,
                        () -> false, () -> showChatAdminItemsConfigurator(fragment), false, true)
        );
        handleMenuAlert(getString(R.string.NM_ChatMenuShortcuts), menuItems, fragment);
    }

    private static void showChatAdminItemsConfigurator(BaseFragment fragment) {
        List<MenuItemConfig> menuItems = Arrays.asList(
                new MenuItemConfig(getString(R.string.Reactions), R.drawable.msg_reactions2,
                        () -> AppConfig.adminsReactions, () -> AppConfig.toggleAdminsReactions(), false, false),
                new MenuItemConfig(getString(R.string.ChannelPermissions), R.drawable.msg_permissions,
                        () -> AppConfig.adminsPermissions, () -> AppConfig.toggleAdminsPermissions(), false, false),
                new MenuItemConfig(getString(R.string.ChannelAdministrators), R.drawable.msg_admins,
                        () -> AppConfig.adminsAdministrators, () -> AppConfig.toggleAdminsAdministrators(), false, false),
                new MenuItemConfig(getString(R.string.ChannelMembers), R.drawable.msg_groups,
                        () -> AppConfig.adminsMembers, () -> AppConfig.toggleAdminsMembers(), false, false),
                new MenuItemConfig(getString(R.string.StatisticsAndBoosts), R.drawable.msg_stats,
                        () -> AppConfig.adminsStatistics, () -> AppConfig.toggleAdminsStatistics(), false, false),
                new MenuItemConfig(getString(R.string.EventLog), R.drawable.msg_log,
                        () -> AppConfig.adminsRecentActions, () -> AppConfig.toggleAdminsRecentActions(), false, false)
        );
        handleMenuAlert(getString(R.string.NM_AdminActions), menuItems, fragment);
    }

    private String getNotificationSoundValue() {
        return switch (AppConfig.notificationSound) {
            case AppConfig.NOTIF_SOUND_DEFAULT -> getString(R.string.Default);
            case AppConfig.NOTIF_SOUND_IOS -> "iOS";
            default -> getString(R.string.PopupDisabled);
        };
    }

    private void showNotificationSoundSelector(Runnable runnable) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();
        keys.add(getString(R.string.PopupDisabled)); values.add(AppConfig.NOTIF_SOUND_DISABLE);
        keys.add(getString(R.string.Default)); values.add(AppConfig.NOTIF_SOUND_DEFAULT);
        keys.add("iOS"); values.add(AppConfig.NOTIF_SOUND_IOS);
        PopupHelper.show(keys, getString(R.string.NotificationsSound), values.indexOf(AppConfig.notificationSound), getContext(), i -> {
            AppConfig.setNotificationSound(values.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private String getVibrationValue() {
        return switch (AppConfig.vibrateInChats) {
            case AppConfig.VIBRATE_CLICK -> getString(R.string.NM_Vibrate_Click);
            case AppConfig.VIBRATE_WAVE -> getString(R.string.NM_Vibrate_Wave);
            case AppConfig.VIBRATE_KEYBOARD -> getString(R.string.NM_Vibrate_Keyboard);
            case AppConfig.VIBRATE_LONG -> getString(R.string.NM_Vibrate_Long);
            default -> getString(R.string.NM_Vibrate_Off);
        };
    }

    private void showVibrationSelector(Runnable runnable) {
        ArrayList<String> keys = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();
        keys.add(getString(R.string.NM_Vibrate_Off)); values.add(AppConfig.VIBRATE_DISABLE);
        keys.add(getString(R.string.NM_Vibrate_Click)); values.add(AppConfig.VIBRATE_CLICK);
        keys.add(getString(R.string.NM_Vibrate_Wave)); values.add(AppConfig.VIBRATE_WAVE);
        keys.add(getString(R.string.NM_Vibrate_Keyboard)); values.add(AppConfig.VIBRATE_KEYBOARD);
        keys.add(getString(R.string.NM_Vibrate_Long)); values.add(AppConfig.VIBRATE_LONG);
        PopupHelper.show(keys, getString(R.string.NM_VibrateInChats), values.indexOf(AppConfig.vibrateInChats), getContext(), i -> {
            AppConfig.setVibrateInChats(values.get(i));
            if (runnable != null) runnable.run();
        });
    }

    private static void handleMenuAlert(String title, List<MenuItemConfig> items, BaseFragment fragment) {
        ArrayList<String> prefTitle = new ArrayList<>();
        ArrayList<Integer> prefIcon = new ArrayList<>();
        ArrayList<Boolean> prefCheck = new ArrayList<>();
        ArrayList<Boolean> prefCheckInvisible = new ArrayList<>();
        ArrayList<Boolean> prefDivider = new ArrayList<>();
        ArrayList<Runnable> clickListener = new ArrayList<>();

        for (MenuItemConfig item : items) {
            prefTitle.add(item.title);
            prefIcon.add(item.iconRes);
            prefCheck.add(item.isChecked.get());
            prefCheckInvisible.add(item.isCheckInvisible);
            prefDivider.add(item.divider);
            clickListener.add(item.toggle);
        }

        PopupHelper.showSwitchAlert(title, fragment, prefTitle, prefIcon, prefCheck, prefCheckInvisible,
                null, prefDivider, clickListener, null);
    }

    public static class MenuItemConfig {
        String title;
        int iconRes;
        Supplier<Boolean> isChecked;
        Runnable toggle;
        boolean divider;
        boolean isCheckInvisible;

        MenuItemConfig(String title, int iconRes, Supplier<Boolean> isChecked, Runnable toggle, boolean divider, boolean isCheckInvisible) {
            this.title = title;
            this.iconRes = iconRes;
            this.isChecked = isChecked;
            this.toggle = toggle;
            this.divider = divider;
            this.isCheckInvisible = isCheckInvisible;
        }
    }
}
