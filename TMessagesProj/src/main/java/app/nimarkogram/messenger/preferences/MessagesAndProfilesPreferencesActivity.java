/* Modifications Copyright (C) 2026 Ettacent */

/* Copyright github.com/arsLan4k1390, 2022-2026. Licensed under GNU GPL v2 or later. */

package app.nimarkogram.messenger.preferences;

import org.telegram.tlgen.*;
import org.telegram.messenger.NotificationCenter;

import static org.telegram.messenger.AndroidUtilities.distance;
import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.os.Bundle;
import org.telegram.messenger.BirthdayController;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.ui.Business.ProfileHoursCell;
import org.telegram.ui.Business.ProfileLocationCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.LocationActivity;
import org.telegram.ui.ProfileActivity;
import app.nimarkogram.messenger.utils.RegDate;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.ActionBar.SimpleTextView;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.NotificationsCheckCell;
import org.telegram.ui.Cells.ProfileChannelCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextDetailCell;
import app.nimarkogram.messenger.preferences.components.MessageSettingsPreview;
import org.telegram.ui.Components.AnimatedColor;
import org.telegram.ui.Components.AnimatedEmojiDrawable;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.CubicBezierInterpolator;

import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.Premium.PremiumGradient;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SimpleThemeDescription;
import org.telegram.ui.Components.ViewPagerFixed;
import org.telegram.ui.Stars.StarGiftPatterns;
import org.telegram.ui.Stories.StoriesUtilities;
import org.telegram.ui.UserInfoActivity;

import java.util.ArrayList;
import java.util.Locale;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.utils.AppExtra;

public class MessagesAndProfilesPreferencesActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    static final int SETTING_SHOW_SECONDS = 1;
    static final int SETTING_PREMIUM_STATUSES = 2;
    static final int SETTING_REPLY_BACKGROUND = 3;
    static final int SETTING_REPLY_COLORS = 4;
    static final int SETTING_REPLY_EMOJI = 5;
    static final int SETTING_EDITED = 6;
    static final int SETTING_FORWARD_DATE = 7;

    private final boolean originalSeconds = AppConfig.showSeconds;
    static final int SETTING_PROFILE_CHANNEL = 101;
    static final int SETTING_PROFILE_ID_DC = 102;
    static final int SETTING_PROFILE_BIRTHDAY = 103;
    static final int SETTING_PROFILE_BUSINESS = 104;
    static final int SETTING_PROFILE_COLOR = 105;
    static final int SETTING_PROFILE_PREMIUM = 107;
    static final int SETTING_PROFILE_EMOJI = 106;

    private static final int REPLY_BACKGROUND_COLOR_ID = 13;

    private MessageProfileLayout contentView;
    private ColoredActionBar colorBar;

    private final int PAGE_MESSAGE = 0;
    private final int PAGE_PROFILE = 1;

    public Page messagePage;
    public Page profilePage;

    private TLGen_UserFull fullUser;
    private int profileLoginTime;
    private long profileOwner;
    private ProfileChannelCell.ChannelMessageFetcher channelFetcher;
    private final ProfileChannelCell.PreviewState channelPreviewState =
            new ProfileChannelCell.PreviewState(this::channelPageVisible, this::canUseProfile);

    private boolean channelPageVisible() {
        return !profileClosed && !isFinished && !isPaused() && currentAccount == UserConfig.selectedAccount
                && viewPager != null && viewPager.getPositionVisibility(pagerPosition(PAGE_PROFILE)) > 0
                && profileOwner != 0 && profileOwner == getUserConfig().getClientUserId()
                && profileLoginTime == getUserConfig().loginTime;
    }

    private boolean profileRequested;
    private boolean checkChannel;
    private boolean hoursExpanded;
    private boolean localTime;
    private boolean profileClosed;
    private boolean updatePosted;

    private TLGen_User selfUser() {
        long uid = getUserConfig().getClientUserId();
        if (uid == 0) return null;
        TLGen_User user = getMessagesController().getUser(uid);
        if (user == null || user.id != uid) user = getUserConfig().getCurrentUser();
        return user != null && user.id == uid ? user : null;
    }

    private boolean canUseProfile() {
        return !profileClosed && !isFinished && !finishing && !isRemovingFromStack() && !isPaused()
                && currentAccount == UserConfig.selectedAccount && profileLoginTime == getUserConfig().loginTime
                && fragmentView != null && fragmentView.isAttachedToWindow()
                && viewPager != null && getCurrentPage() == profilePage
                && profileOwner != 0 && profileOwner == getUserConfig().getClientUserId();
    }

    private Runnable profileAction(Runnable action) {
        long userId = profileOwner;
        int login = profileLoginTime;
        return () -> {
            if (userId == profileOwner && login == profileLoginTime && canUseProfile()) action.run();
        };
    }

    private final Runnable profileUpdate = () -> {
        updatePosted = false;
        if (profileClosed || profilePage == null || fragmentView == null || isFinished
                || this.viewPager == null || getCurrentPage() != profilePage) return;
        if (profilePage.listView.isComputingLayout()) {
            scheduleProfileUpdate();
            return;
        }
        readProfile(true);
        TLGen_User user = selfUser();
        profilePage.selectedColor = profileColor(user);
        colorBar.setColor(resolveProfileColor(profilePage.selectedColor), true);
        profilePage.selectedEmoji = profileEmoji(user);
        profilePage.updateRows(true);
    };

    private static int profileColor(TLGen_User user) {
        return user != null && AppConfig.profileBackgroundColor ? UserObject.getProfileColorId(user) : -1;
    }

    private MessagesController.PeerColor resolveProfileColor(int id) {
        TLGen_User user = selfUser();
        if (user == null || !AppConfig.profileBackgroundColor) return null;
        if (org.telegram.messenger.DialogObject.isEmojiStatusCollectible(user.emoji_status)) {
            MessagesController.PeerColor collectible = MessagesController.PeerColor.fromCollectible(user.emoji_status);
            if (collectible != null) return collectible;
        }
        MessagesController.PeerColors colors = getMessagesController().profilePeerColors;
        return id < 0 || colors == null ? null : colors.getColor(id);
    }

    private void enterProfile() {
        if (fullUser == null) profileRequested = false;
        checkChannel = true;
        scheduleProfileUpdate();
    }

    private void scheduleProfileUpdate() {
        if (profileClosed || updatePosted || fragmentView == null) return;
        updatePosted = true;
        AndroidUtilities.runOnUIThread(profileUpdate);
    }

    private void clearChannelPreview() {
        channelPreviewState.finish();
        channelFetcher = null;
        if (profilePage == null) return;
        RecyclerListView list = profilePage.listView;
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof ProfileChannelCell cell) {
                cell.set(null, null, null, 0);
            }
        }
    }

    private void readProfile(boolean load) {
        final TLGen_User me = selfUser();
        long uid = me == null ? 0 : me.id;
        if (profileOwner != uid || profileLoginTime != getUserConfig().loginTime) {
            profileLoginTime = getUserConfig().loginTime;
            profileOwner = uid;
            clearChannelPreview();
            fullUser = null;
            profileRequested = hoursExpanded = localTime = false;
        }
        if (uid == 0) return;
        TLGen_UserFull cached = getMessagesController().getUserFull(uid);
        if (cached != null && cached.id == uid) fullUser = cached;
        TLGen_Chat channel = linkedChannel();
        if (channel == null || channelFetcher != null && channelFetcher.channel_id != channel.id) {
            clearChannelPreview();
        } else if (channelFetcher != null && channelFetcher.message_id != fullUser.personal_channel_message) {
            channelFetcher = null;
        }
        if (!load || isPaused() || currentAccount != UserConfig.selectedAccount) return;
        if (fullUser == null && !profileRequested) {
            profileRequested = true;
            getMessagesController().loadFullUser(me, classGuid, false);
        }
        if (channel == null) return;
        if (channelFetcher == null) {
            checkChannel = true;
            channelFetcher = new ProfileChannelCell.ChannelMessageFetcher(currentAccount);
            channelFetcher.fetch(fullUser);
            watchChannel();
            if (!channelFetcher.loading) scheduleProfileUpdate();
        } else if (checkChannel && !channelFetcher.loading) {
            checkChannel = false;
            if (channelFetcher.refreshLatest(channel.id, false)) watchChannel();
        }
    }

    private void watchChannel() {
        final ProfileChannelCell.ChannelMessageFetcher fetcher = channelFetcher;
        if (fetcher == null || !fetcher.loading) return;
        final long uid = profileOwner;
        java.lang.ref.WeakReference<MessagesAndProfilesPreferencesActivity> ref =
                new java.lang.ref.WeakReference<>(this);
        fetcher.subscribe(() -> {
            MessagesAndProfilesPreferencesActivity screen = ref.get();
            if (screen != null && screen.channelFetcher == fetcher && screen.profileOwner == uid
                    && screen.canUseProfile()) screen.scheduleProfileUpdate();
        });
    }

    private void channelEvent(int event, Object[] args) {
        if (channelFetcher == null || args.length < 2 || !canUseProfile()) return;
        TLGen_Chat channel = linkedChannel();
        if (channel == null || channel.id != channelFetcher.channel_id) return;
        long id = channel.id;
        if (event == NotificationCenter.messagesDeleted) {
            if (args[1] instanceof Long chatId && chatId == id && args[0] instanceof java.util.List<?> ids
                    && !(args.length > 2 && Boolean.TRUE.equals(args[2])) && channelFetcher.onDeleted(id, ids)) {
                if (channelFetcher.refreshLatest(id, true)) watchChannel();
                scheduleProfileUpdate();
            }
        } else if (event == NotificationCenter.messageReceivedByServer) {
            if (args.length > 3 && args[3] instanceof Long dialogId && dialogId == -id
                    && !(args.length > 6 && Boolean.TRUE.equals(args[6])) && channelFetcher.refreshLatest(id, false)) {
                watchChannel();
                scheduleProfileUpdate();
            }
        } else if ((event == NotificationCenter.didReceiveNewMessages || event == NotificationCenter.replaceMessagesObjects)
                && args[0] instanceof Long dialogId && dialogId == -id && args[1] instanceof java.util.List<?> changes
                && !(args.length > 2 && Boolean.TRUE.equals(args[2]))
                && channelFetcher.onMessages(id, changes, event == NotificationCenter.replaceMessagesObjects)) {
            scheduleProfileUpdate();
        }
    }

    private TLGen_Chat linkedChannel() {
        if (!AppConfig.profileChannelPreview || currentAccount != UserConfig.selectedAccount
                || fullUser == null || fullUser.id != profileOwner || (fullUser.flags2 & 64) == 0
                || fullUser.personal_channel_id <= 0 || profileOwner != getUserConfig().getClientUserId()
                || profileLoginTime != getUserConfig().loginTime) return null;
        TLGen_Chat chat = getMessagesController().getChat(fullUser.personal_channel_id);
        return chat != null && chat.id == fullUser.personal_channel_id && !ChatObject.isKickedFromChat(chat)
                && (ChatObject.isPublic(chat) || !ChatObject.isNotInChat(chat)) ? chat : null;
    }

    private void openEditor() {
        if (canUseProfile()) {
            presentFragment(new UserInfoActivity());
        }
    }

    private void editBirthday() {
        if (canUseProfile()) presentFragment(UserInfoActivity.forBirthday());
    }

    private void copyValue(String text, View view) {
        if (!canUseProfile() || text == null || text.isEmpty() || !AndroidUtilities.addToClipboard(text)) return;
        BulletinFactory.of(this).createCopyBulletin(getString(R.string.TextCopied)).show();
        if (!AppConfig.disableVibration && view != null) view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
    }

    private void openLocation() {
        if (!canUseProfile() || fullUser == null || fullUser.business_location == null) return;
        TLGen_BusinessLocation location = fullUser.business_location;
        if (location.geo_point == null || location.geo_point instanceof TLGen_GeoPoint_geoPointEmpty) {
            if (location.address != null && !location.address.isEmpty() && getParentActivity() != null) {
                try {
                    android.net.Uri uri = android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(location.address));
                    getParentActivity().startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, uri));
                } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                    BulletinFactory.of(this).createErrorBulletin(getString(R.string.ErrorOccurred)).show();
                }
            }
            return;
        }
        LocationActivity map = new LocationActivity(3) {
            @Override protected boolean disablePermissionCheck() { return true; }
        };
        map.setResourceProvider(getResourceProvider());
        TLRPC.TL_message message = new TLRPC.TL_message();
        message.local_id = -1;
        message.peer_id = getMessagesController().getPeer(profileOwner);
        TLRPC.TL_messageMediaGeo media = new TLRPC.TL_messageMediaGeo();
        media.geo = location.geo_point;
        media.address = location.address;
        message.media = media;
        map.setSharingAllowed(false);
        map.setMessageObject(new MessageObject(currentAccount, message, false, false));
        presentFragment(map);
    }

    @Override public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount || profileClosed) return;
        if (id == NotificationCenter.didReceiveNewMessages || id == NotificationCenter.replaceMessagesObjects
                || id == NotificationCenter.messageReceivedByServer || id == NotificationCenter.messagesDeleted) {
            channelEvent(id, args);
            return;
        }
        if (id == NotificationCenter.userInfoDidLoad && args.length > 1 && args[0] instanceof Long uid
                && uid == getUserConfig().getClientUserId() && args[1] instanceof TLGen_UserFull full && full.id == uid) {
            fullUser = full;
            scheduleProfileUpdate();
        } else if (id == NotificationCenter.updateInterfaces && args.length > 0 && args[0] instanceof Integer mask
                && (mask & (MessagesController.UPDATE_MASK_NAME | MessagesController.UPDATE_MASK_AVATAR
                    | MessagesController.UPDATE_MASK_EMOJI_STATUS)) != 0 && viewPager != null && getCurrentPage() == profilePage) {
            scheduleProfileUpdate();
        }
    }

    @Override public void onResume() {
        super.onResume();
        if (viewPager != null && getCurrentPage() == profilePage) enterProfile();
        channelPreviewState.onPresentationChanged();
    }

    private boolean pagerRtl;

    private int pagerPosition(int page) {
        return pagerRtl ? 1 - page : page;
    }

    public Page getCurrentPage() {
        return viewPager.getCurrentPosition() == pagerPosition(PAGE_MESSAGE) ? messagePage : profilePage;
    }

    private static long profileEmoji(TLGen_User user) {
        if (user == null || !AppConfig.profileBackgroundEmoji) return 0;
        if (org.telegram.messenger.DialogObject.isEmojiStatusCollectible(user.emoji_status)) {
            return ((TLRPC.TL_emojiStatusCollectible) user.emoji_status).pattern_document_id;
        }
        return UserObject.getOnlyProfileEmojiId(user);
    }

    private class Page extends FrameLayout {

        private ProfilePreviewCard profileCard;

        private RecyclerListView listView;
        private RecyclerView.Adapter listAdapter;
        private SettingsSearchHighlight settingHighlight;

        private int selectedColor;
        private long selectedEmoji;
        private MessageSettingsPreview messagesCellPreview;
        private int pencilRow = -1;
        private int originalDateRow = -1;
        private int repliesHeaderRow = -1;

        int rowCount;

        int previewRow = -1;
        int messagePreviewDivisorRow = -1;
        int headerRow = -1;

        int timeWithSecondsSwitchRow = -1;
        int premiumStatusSwitchRow = -1;
        int replyBackgroundSwitchRow = -1;
        int replyColorSwitchRow = -1;
        int replyEmojiSwitchRow = -1;

        int infoHeaderRow;
        int idDcPreviewRow;
        int birthdayPreviewRow;
        int businessHoursPreviewRow;
        int businessLocationPreviewRow;
        int channelPreviewRow;
        int channelPreviewDivisorRow = -1;

        int channelPreviewSwitchRow = -1;
        int showDcIdSwitchRow = -1;
        int birthdayPreviewSwitchRow = -1;
        int businessPreviewSwitchRow = -1;
        int profilePreviewDivisorRow = -1;
        int profileBackgroundSwitchRow = -1;
        int profileEmojiSwitchRow = -1;

        private final ArrayList<Integer> rowKeys = new ArrayList<>();

        private final int VIEW_TYPE_MESSAGE = 0;
        private final int VIEW_TYPE_HEADER = 1;
        private final int VIEW_TYPE_SWITCH = 2;
        private final int VIEW_TYPE_TEXT_DETAIL = 4;
        private final int VIEW_TYPE_CHANNEL = 5;
        private final int VIEW_TYPE_SHADOW = 6;
        private final int VIEW_TYPE_HOURS = 8;
        private final int VIEW_TYPE_LOCATION = 9;
        private final int VIEW_TYPE_PROFILE_PREVIEW = 7;

        private final int type;
        public Page(Context context, int type) {
            super(context);
            this.type = type;

            TLGen_User user = selfUser();

            if (type == PAGE_PROFILE) {
                selectedColor = profileColor(user);
                selectedEmoji = profileEmoji(user);
            } else {
                if (user != null && user.premium && UserObject.getColorId(user) != -1) {
                    selectedColor = AppConfig.replyCustomColors ? UserObject.getColorId(user) : -1;
                } else {
                    selectedColor = AppConfig.replyCustomColors ? REPLY_BACKGROUND_COLOR_ID : -1;
                }
            }

            listView = new RecyclerListView(getContext(), getResourceProvider());
            listView.setAccessibleItemClicks(true);
            listView.setClipToPadding(false);
            ((DefaultItemAnimator) listView.getItemAnimator()).setSupportsChangeAnimations(false);
            listView.setLayoutManager(new LinearLayoutManager(getContext()));
            listView.setAdapter(listAdapter = new RecyclerListView.SelectionAdapter() {
                @Override
                public boolean isEnabled(RecyclerView.ViewHolder holder) {
                    return holder.getItemViewType() == VIEW_TYPE_SWITCH
                            || holder.getItemViewType() == VIEW_TYPE_TEXT_DETAIL || holder.getItemViewType() == VIEW_TYPE_CHANNEL
                            || holder.getItemViewType() == VIEW_TYPE_HOURS || holder.getItemViewType() == VIEW_TYPE_LOCATION
                            || holder.getItemViewType() == VIEW_TYPE_PROFILE_PREVIEW;
                }

                @NonNull
                @Override
                public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                    View view;
                    switch (viewType) {
                        case VIEW_TYPE_MESSAGE:
                            view = new MessageSettingsPreview(getContext(), MessagesAndProfilesPreferencesActivity.this);
                            break;
                        case VIEW_TYPE_HEADER:
                            HeaderCell header = new HeaderCell(getContext());
                            view = header;
                            break;
                        case VIEW_TYPE_SWITCH:
                            NotificationsCheckCell switchCell = new NotificationsCheckCell(
                                    getContext(), 21, 60, false, getResourceProvider());
                            view = switchCell;
                            break;
                        case VIEW_TYPE_HOURS:
                            view = new ProfileHoursCell(getContext(), getResourceProvider());
                            break;
                        case VIEW_TYPE_LOCATION:
                            view = new ProfileLocationCell(getContext(), getResourceProvider());
                            break;
                        case VIEW_TYPE_TEXT_DETAIL:
                            TextDetailCell textDetailCell = new TextDetailCell(getContext(), getResourceProvider(), true, true);
                            textDetailCell.setContentDescriptionValueFirst(true);
                            view = textDetailCell;
                            break;
                        case VIEW_TYPE_CHANNEL:
                            view = new ProfileChannelCell(getContext(), MessagesAndProfilesPreferencesActivity.this,
                                    getResourceProvider(), true);
                            break;
                        case VIEW_TYPE_PROFILE_PREVIEW:
                            view = new ProfilePreviewCard(getContext());
                            break;
                        case VIEW_TYPE_SHADOW:
                        default: {
                            view = new ShadowSectionCell(getContext());
                            break;
                        }
                    }
                    return new RecyclerListView.Holder(view);
                }

                @Override
                public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
                    switch (getItemViewType(position)) {
                        case VIEW_TYPE_MESSAGE:
                            messagesCellPreview = (MessageSettingsPreview) holder.itemView;
                            messagesCellPreview.refresh(false);
                            break;
                        case VIEW_TYPE_PROFILE_PREVIEW:
                            profileCard = (ProfilePreviewCard) holder.itemView;
                            profileCard.bind(selectedColor, selectedEmoji);
                            break;
                        case VIEW_TYPE_HEADER: {
                            HeaderCell headerCell = (HeaderCell) holder.itemView;
                            headerCell.setText("");
                            if (position == infoHeaderRow) {
                                headerCell.setText(getString(R.string.Info));
                            } else if (position == repliesHeaderRow) {
                                headerCell.setText(getString(R.string.NM_CP_Replies));
                            } else if (position == headerRow) {
                                if (type == PAGE_MESSAGE) {
                                    headerCell.setText(getString(R.string.NM_CP_Time));
                                } else {
                                    headerCell.setText(getString(R.string.NM_MP_CustomizeProfile));
                                }
                            }
                            break;
                        }
                        case VIEW_TYPE_SWITCH: {
                            NotificationsCheckCell switchCell = (NotificationsCheckCell) holder.itemView;
                            if (position == timeWithSecondsSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Seconds,
                                        R.string.NM_CP_SecondsHint, AppConfig.showSeconds, true);
                            } else if (position == pencilRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Pencil,
                                        R.string.NM_CP_PencilHint, AppConfig.showPencilIcon, true);
                            } else if (position == originalDateRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Original,
                                        R.string.NM_CP_OriginalHint, AppConfig.msgForwardDate, false);
                            } else if (position == premiumStatusSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Premium,
                                        R.string.NM_CP_PremiumHint, !AppConfig.disablePremiumStatuses, type == PAGE_PROFILE);
                            } else if (position == replyBackgroundSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ReplyBackground,
                                        R.string.NM_MP_ReplyBackground_Desc, AppConfig.replyBackground, true);
                            } else if (position == replyColorSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Colors,
                                        R.string.NM_CP_ColorsHint, AppConfig.replyCustomColors, true);
                            } else if (position == replyEmojiSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_CP_Pattern,
                                        R.string.NM_CP_PatternHint, AppConfig.replyBackgroundEmoji, false);
                            } else if (position == channelPreviewSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ProfileChannelPreview,
                                        R.string.NM_MP_ProfileChannelPreview_Desc, AppConfig.profileChannelPreview, false);
                            } else if (position == showDcIdSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ShowIdDc,
                                        R.string.NM_MP_ShowIdDc_Desc, AppConfig.showIDDC, false);
                            } else if (position == birthdayPreviewSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ProfileBirthDatePreview,
                                        R.string.NM_MP_ProfileBirthDatePreview_Desc, AppConfig.profileBirthDatePreview, false);
                            } else if (position == businessPreviewSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ProfileBusinessPreview,
                                        R.string.NM_MP_ProfileBusinessPreview_Desc, AppConfig.profileBusinessPreview, false);
                            } else if (position == profileBackgroundSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ProfileBackgroundColor,
                                        R.string.NM_MP_ProfileBackgroundColor_Desc, AppConfig.profileBackgroundColor, false);
                            } else if (position == profileEmojiSwitchRow) {
                                bindSwitch(switchCell, R.string.NM_MP_ProfileBackgroundEmoji,
                                        R.string.NM_MP_ProfileBackgroundEmoji_Desc, AppConfig.profileBackgroundEmoji, true);
                            }
                            break;
                        }
                        case VIEW_TYPE_TEXT_DETAIL: {
                            TextDetailCell detailCell = (TextDetailCell) holder.itemView;
                            detailCell.setImage(null);
                            detailCell.setImageClickListener(null);
                            detailCell.textView.setTextColor(getThemedColor(Theme.key_windowBackgroundWhiteBlackText));
                            final TLGen_User me = selfUser();
                            if (position == idDcPreviewRow && me != null) {
                                final long uid = me.id;
                                int dcId = AppExtra.resolveDcId(currentAccount, me, null);
                                detailCell.setTextAndValue(AppExtra.profileIdLabel(uid), AppExtra.profileDCLabel(dcId), false);
                                if (RegDate.isEstimatable(uid)) {
                                    Drawable calendar = ContextCompat.getDrawable(detailCell.getContext(), R.drawable.msg_calendar2);
                                    if (calendar != null) {
                                        calendar = calendar.mutate();
                                        calendar.setColorFilter(new PorterDuffColorFilter(
                                                getThemedColor(Theme.key_windowBackgroundWhiteBlueHeader), PorterDuff.Mode.SRC_IN));
                                        detailCell.setImage(calendar, getString(R.string.NM_RegDate));
                                        detailCell.setImageClickListener(v -> {
                                            if (canUseProfile() && uid == profileOwner && holder.getAdapterPosition() == idDcPreviewRow && idDcPreviewRow >= 0) {
                                                BulletinFactory.of(MessagesAndProfilesPreferencesActivity.this)
                                                        .createSimpleBulletin(R.raw.info, getString(R.string.NM_RegDate),
                                                                RegDate.estimateStringOrUnknown(uid)).show();
                                            }
                                        });
                                    }
                                }
                            } else if (position == birthdayPreviewRow && fullUser != null && fullUser.birthday != null) {
                                final boolean today = BirthdayController.isToday(fullUser);
                                String value = UserInfoActivity.profileBirthdayString(fullUser.birthday, today);
                                detailCell.setTextAndValue(Emoji.replaceWithRestrictedEmoji(value, detailCell.textView, () -> {
                                    if (holder.getAdapterPosition() == birthdayPreviewRow && birthdayPreviewRow >= 0
                                            && holder.itemView.isAttachedToWindow() && canUseProfile()) {
                                        detailCell.post(() -> {
                                            if (holder.getAdapterPosition() == birthdayPreviewRow && birthdayPreviewRow >= 0
                                                    && canUseProfile()) listAdapter.notifyItemChanged(birthdayPreviewRow);
                                        });
                                    }
                                }), getString(today ? R.string.ProfileBirthdayToday : R.string.ProfileBirthday),
                                        businessHoursPreviewRow >= 0 || businessLocationPreviewRow >= 0);
                            } else {
                                detailCell.setTextAndValue("", "", false);
                            }
                            break;
                        }
                        case VIEW_TYPE_LOCATION:
                            ((ProfileLocationCell) holder.itemView).set(fullUser == null ? null : fullUser.business_location, false);
                            break;
                        case VIEW_TYPE_HOURS: {
                            ProfileHoursCell cell = (ProfileHoursCell) holder.itemView;
                            cell.setOnTimezoneSwitchClick(v -> changeHours(cell, true));
                            bindHours(cell);
                            break;
                        }
                        case VIEW_TYPE_CHANNEL: {
                            TLGen_Chat channel = linkedChannel();
                            ProfileChannelCell cell = (ProfileChannelCell) holder.itemView;
                            boolean matching = channel != null && channelFetcher != null && channelFetcher.channel_id == channel.id
                                    && channelFetcher.message_id == fullUser.personal_channel_message;
                            cell.set(channel, matching ? channelFetcher.messageObjects : null,
                                    channel != null ? channelPreviewState : null, channel != null ? channel.id : 0);
                            break;
                        }
                    }
                }

                @Override
                public int getItemCount() {
                    return rowCount;
                }

                @Override
                public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
                    if (holder.itemView == messagesCellPreview) messagesCellPreview = null;
                    if (holder.itemView == profileCard) profileCard = null;
                    super.onViewRecycled(holder);
                }

                @Override
                public int getItemViewType(int position) {
                    if (position == previewRow) {
                        return type == PAGE_PROFILE ? VIEW_TYPE_PROFILE_PREVIEW : VIEW_TYPE_MESSAGE;
                    }
                    if (position == infoHeaderRow || position == headerRow || position == repliesHeaderRow) {
                        return VIEW_TYPE_HEADER;
                    }
                    if (position == pencilRow || position == originalDateRow
                            || position == timeWithSecondsSwitchRow || position == premiumStatusSwitchRow || position == replyBackgroundSwitchRow || position == replyColorSwitchRow || position == replyEmojiSwitchRow
                            || position == channelPreviewSwitchRow || position == showDcIdSwitchRow || position == birthdayPreviewSwitchRow || position == businessPreviewSwitchRow || position == profileBackgroundSwitchRow || position == profileEmojiSwitchRow) {
                        return VIEW_TYPE_SWITCH;
                    }
                    if (position == businessHoursPreviewRow) return VIEW_TYPE_HOURS;
                    if (position == businessLocationPreviewRow) return VIEW_TYPE_LOCATION;
                    if (position == idDcPreviewRow || position == birthdayPreviewRow) {
                        return VIEW_TYPE_TEXT_DETAIL;
                    }
                    if (position == channelPreviewRow) {
                        return VIEW_TYPE_CHANNEL;
                    }
                    return VIEW_TYPE_SHADOW;
                }
            });
            listView.setOnItemClickListener((view, position) -> {
                final TLGen_User me = selfUser();

                if (position == premiumStatusSwitchRow || type == PAGE_MESSAGE && getItemSetting(position) != 0) {
                    MessageSettingsPreview preview = messagePage.messagesCellPreview;
                    if (preview != null) {
                        preview.beforeChange(position == timeWithSecondsSwitchRow ? MessageSettingsPreview.TIME
                                : position == pencilRow ? MessageSettingsPreview.EDIT
                                : position == originalDateRow ? MessageSettingsPreview.DATE : MessageSettingsPreview.REPLY);
                    }
                    boolean checked;
                    if (position == timeWithSecondsSwitchRow) {
                        AppConfig.toggleShowSeconds();
                        LocaleController.getInstance().recreateFormatters();
                        checked = AppConfig.showSeconds;
                    } else if (position == pencilRow) {
                        AppConfig.toggleShowPencilIcon();
                        checked = AppConfig.showPencilIcon;
                    } else if (position == originalDateRow) {
                        AppConfig.toggleMsgForwardDate();
                        checked = AppConfig.msgForwardDate;
                    } else if (position == premiumStatusSwitchRow) {
                        AppConfig.toggleDisablePremiumStatuses();
                        checked = !AppConfig.disablePremiumStatuses;
                        if (profilePage.profileCard != null) profilePage.profileCard.preview.updatePremiumStatus(true);
                    } else if (position == replyBackgroundSwitchRow) {
                        AppConfig.toggleReplyBackground();
                        checked = AppConfig.replyBackground;
                    } else if (position == replyColorSwitchRow) {
                        AppConfig.toggleReplyCustomColors();
                        checked = AppConfig.replyCustomColors;
                        selectedColor = checked ? (me != null && me.premium && UserObject.getColorId(me) != -1
                                ? UserObject.getColorId(me) : REPLY_BACKGROUND_COLOR_ID) : -1;
                    } else {
                        AppConfig.toggleReplyBackgroundEmoji();
                        checked = AppConfig.replyBackgroundEmoji;
                    }
                    setSwitchChecked(view, checked);
                    if (preview != null) preview.refresh(true);
                } else if (type == PAGE_PROFILE && position == previewRow) {
                    if (canUseProfile()) {
                        presentFragment(ProfileActivity.of(profileOwner));
                    }
                } else if (position == idDcPreviewRow) {
                    copyValue(Long.toString(profileOwner), view);
                } else if (position == birthdayPreviewRow) {
                    editBirthday();
                } else if (position == businessHoursPreviewRow) {
                    if (view instanceof ProfileHoursCell) changeHours((ProfileHoursCell) view, false);
                } else if (position == businessLocationPreviewRow) {
                    openLocation();
                } else if (position == channelPreviewRow) {
                    if (!canUseProfile()) return;
                    TLGen_Chat channel = linkedChannel();
                    if (channel != null) {
                        Bundle args = new Bundle();
                        args.putLong("chat_id", channel.id);
                        presentFragment(new ChatActivity(args));
                    }
                } else if (position == channelPreviewSwitchRow) {
                    AppConfig.toggleProfileChannelPreview();
                    readProfile(true);
                    setSwitchChecked(view, AppConfig.profileChannelPreview);

                    profilePage.updateRows();
                } else if (position == showDcIdSwitchRow) {
                    AppConfig.toggleShowIDDC();
                    setSwitchChecked(view, AppConfig.showIDDC);

                    profilePage.updateRows();
                } else if (position == birthdayPreviewSwitchRow) {
                    AppConfig.toggleProfileBirthDatePreview();
                    setSwitchChecked(view, AppConfig.profileBirthDatePreview);

                    profilePage.updateRows();
                } else if (position == businessPreviewSwitchRow) {
                    AppConfig.toggleProfileBusinessPreview();
                    setSwitchChecked(view, AppConfig.profileBusinessPreview);

                    profilePage.updateRows();
                } else if (position == profileBackgroundSwitchRow) {
                    AppConfig.toggleProfileBackgroundColor();
                    setSwitchChecked(view, AppConfig.profileBackgroundColor);

                    selectedColor = profileColor(me);
                    if (type == PAGE_PROFILE && colorBar != null) {
                        colorBar.setColor(resolveProfileColor(selectedColor), true);
                    }
                    if (profileCard != null) {
                        profileCard.setColor(selectedColor, true);
                    }
                } else if (position == profileEmojiSwitchRow) {
                    AppConfig.toggleProfileBackgroundEmoji();
                    setSwitchChecked(view, AppConfig.profileBackgroundEmoji);

                    selectedEmoji = profileEmoji(me);
                    if (profileCard != null) {
                        profileCard.preview.setEmoji(selectedEmoji, true);
                    }
                }
            });
            listView.setOnItemLongClickListener((view, position) -> {
                if (type == PAGE_PROFILE && !canUseProfile()) return false;
                if (position == businessLocationPreviewRow && fullUser != null && fullUser.business_location != null) {
                    TLGen_BusinessLocation location = fullUser.business_location;
                    profileOptions(view)
                            .add(R.drawable.msg_copy, getString(R.string.Copy), profileAction(() -> {
                                if (fullUser != null && fullUser.business_location == location) copyValue(location.address, view);
                            }))
                            .add(R.drawable.msg_edit, getString(R.string.Edit), profileAction(() ->
                                    presentFragment(new org.telegram.ui.Business.LocationActivity()))).show();
                    return true;
                }
                if (position == businessHoursPreviewRow && fullUser != null && fullUser.business_work_hours != null) {
                    final var hours = fullUser.business_work_hours;
                    profileOptions(view)
                            .add(R.drawable.msg_copy, getString(R.string.Copy), profileAction(() -> {
                                if (fullUser != null && fullUser.business_work_hours == hours && selfUser() != null) {
                                    copyValue(org.telegram.ui.Business.OpeningHoursActivity.toString(currentAccount, selfUser(), hours), view);
                                }
                            }))
                            .add(R.drawable.msg_edit, getString(R.string.Edit), profileAction(() ->
                                    presentFragment(new org.telegram.ui.Business.OpeningHoursActivity()))).show();
                    return true;
                }
                if (position == birthdayPreviewRow && fullUser != null && fullUser.birthday != null) {
                    final var birthday = fullUser.birthday;
                    profileOptions(view)
                            .add(R.drawable.msg_copy, getString(R.string.Copy), profileAction(() -> {
                                if (fullUser != null && fullUser.birthday == birthday) copyValue(UserInfoActivity.birthdayString(birthday), view);
                            }))
                            .add(R.drawable.msg_edit, getString(R.string.Edit), profileAction(MessagesAndProfilesPreferencesActivity.this::editBirthday))
                            .show();
                    return true;
                }
                if (position == channelPreviewRow && linkedChannel() != null) {
                    TLGen_Chat currentChannel = linkedChannel();
                    String name = ChatObject.getPublicUsername(currentChannel);
                    ItemOptions options = profileOptions(view);
                    if (name != null && !name.isEmpty()) {
                        options.add(R.drawable.msg_link, getString(R.string.CopyLink),
                                profileAction(() -> {
                                    TLGen_Chat chat = linkedChannel();
                                    if (chat != null && currentChannel.id == chat.id && name.equals(ChatObject.getPublicUsername(chat))) {
                                        copyValue("https://" + getMessagesController().linkPrefix + "/" + name, view);
                                    }
                                }));
                    }
                    options.add(R.drawable.msg_edit, getString(R.string.Edit), profileAction(MessagesAndProfilesPreferencesActivity.this::openEditor)).show();
                    return true;
                }
                return SettingsLinks.shareMessageSetting(MessagesAndProfilesPreferencesActivity.this, view, getItemSetting(position));
            });
            listView.setSections(true);
            addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

            DefaultItemAnimator itemAnimator = new ProfileActivity.ProfileItemAnimator() {
                @Override
                protected int hoursPosition() {
                    return businessHoursPreviewRow;
                }
            };
            itemAnimator.setDurations(350);
            itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
            itemAnimator.setDelayAnimations(false);
            itemAnimator.setSupportsChangeAnimations(false);
            listView.setItemAnimator(itemAnimator);

            updateColors();
            updateRows();
        }

        private ItemOptions profileOptions(View view) {
            return ItemOptions.makeOptions(MessagesAndProfilesPreferencesActivity.this, view)
                    .setLongPressSelectionEnabled(false)
                    .setDrawScrim(false);
        }

        private void bindSwitch(NotificationsCheckCell cell, int titleRes, int descriptionRes,
                                boolean checked, boolean divider) {
            cell.setTextAndValueAndCheck(getString(titleRes), getString(descriptionRes),
                    checked, 0, true, divider);
        }

        private void setSwitchChecked(View view, boolean checked) {
            if (view instanceof NotificationsCheckCell) {
                ((NotificationsCheckCell) view).setChecked(checked);
            }
        }

        private int noticeInset;

        @Override
        protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            int inset = getParent() == viewPager ? viewPager.getTop() : 0;
            if (inset != noticeInset && listView.canScrollVertically(-1)
                    && listView.getLayoutManager() instanceof LinearLayoutManager layout
                    && !layout.hasPendingScrollPosition() && !layout.isSmoothScrolling()) {
                listView.offsetChildrenVertical(noticeInset - inset);
            }
            noticeInset = inset;
            super.onLayout(changed, left, top, right, bottom);
        }

        private void setBottomInset(int bottom) {
            listView.setPadding(listView.getPaddingLeft(), listView.getPaddingTop(), listView.getPaddingRight(), bottom);
        }

        private void bindHours(ProfileHoursCell cell) {
            cell.set(fullUser == null ? null : fullUser.business_work_hours, hoursExpanded, localTime, businessLocationPreviewRow >= 0);
        }

        private void changeHours(ProfileHoursCell cell, boolean timezone) {
            if (listView == null || businessHoursPreviewRow < 0 || cell.getParent() != listView
                    || listView.getChildAdapterPosition(cell) != businessHoursPreviewRow
                    || fullUser == null || fullUser.business_work_hours == null || !canUseProfile()
                    || !cell.canExpand()) return;
            if (timezone) localTime = !localTime;
            hoursExpanded = timezone || !hoursExpanded;
            bindHours(cell);
        }

        private void updateRows() {
            updateRows(false);
        }

        private void updateRows(boolean refreshProfile) {
            final ArrayList<Integer> previousRows = new ArrayList<>(rowKeys);
            rowKeys.clear();
            rowCount = 0;
            previewRow = messagePreviewDivisorRow = headerRow = -1;
            pencilRow = originalDateRow = repliesHeaderRow = -1;
            timeWithSecondsSwitchRow = premiumStatusSwitchRow = -1;
            replyBackgroundSwitchRow = replyColorSwitchRow = replyEmojiSwitchRow = -1;
            infoHeaderRow = idDcPreviewRow = birthdayPreviewRow = -1;
            businessHoursPreviewRow = businessLocationPreviewRow = -1;
            channelPreviewRow = channelPreviewDivisorRow = -1;
            channelPreviewSwitchRow = showDcIdSwitchRow = birthdayPreviewSwitchRow = -1;
            businessPreviewSwitchRow = profilePreviewDivisorRow = -1;
            profileBackgroundSwitchRow = profileEmojiSwitchRow = -1;

            if (type == PAGE_MESSAGE) {
                previewRow = addRow(1);
                messagePreviewDivisorRow = addRow(2);
                headerRow = addRow(3);
                timeWithSecondsSwitchRow = addRow(4);

                pencilRow = addRow(9);
                originalDateRow = addRow(10);
                addRow(11);
                repliesHeaderRow = addRow(12);
                replyBackgroundSwitchRow = addRow(6);
                replyColorSwitchRow = addRow(7);
                replyEmojiSwitchRow = addRow(8);
            }
            if (type == PAGE_PROFILE) {
                previewRow = addRow(18);
                addRow(19);
                TLGen_Chat channel = linkedChannel();
                if (channel != null && (channelFetcher == null || channelFetcher.channel_id != channel.id
                        || channelFetcher.loading || !channelFetcher.loaded || !channelFetcher.messageObjects.isEmpty())) {
                    channelPreviewRow = addRow(20);
                    channelPreviewDivisorRow = addRow(21);
                }
                boolean id = AppConfig.showIDDC && profileOwner != 0;
                boolean birthday = AppConfig.profileBirthDatePreview && fullUser != null && fullUser.birthday != null;
                boolean hours = AppConfig.profileBusinessPreview && fullUser != null && fullUser.business_work_hours != null;
                boolean location = AppConfig.profileBusinessPreview && fullUser != null && fullUser.business_location != null;
                if (id || birthday || hours || location) infoHeaderRow = addRow(22);
                if (id) idDcPreviewRow = addRow(23);
                if (birthday) birthdayPreviewRow = addRow(24);
                if (hours) businessHoursPreviewRow = addRow(25);
                if (location) businessLocationPreviewRow = addRow(26);

                if (infoHeaderRow >= 0) profilePreviewDivisorRow = addRow(27);
                headerRow = addRow(28);
                channelPreviewSwitchRow = addRow(29);
                showDcIdSwitchRow = addRow(30);
                birthdayPreviewSwitchRow = addRow(31);
                businessPreviewSwitchRow = addRow(32);
                premiumStatusSwitchRow = addRow(33);
                profileBackgroundSwitchRow = addRow(34);
                profileEmojiSwitchRow = addRow(35);
            }
            if (listAdapter != null) {
                if (previousRows.isEmpty() && rowCount > 0) {
                    listAdapter.notifyItemRangeInserted(0, rowCount);
                } else {
                    DiffUtil.calculateDiff(new DiffUtil.Callback() {
                        @Override
                        public int getOldListSize() {
                            return previousRows.size();
                        }

                        @Override
                        public int getNewListSize() {
                            return rowKeys.size();
                        }

                        @Override
                        public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
                            return previousRows.get(oldItemPosition).equals(rowKeys.get(newItemPosition));
                        }

                        @Override
                        public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
                            int key = rowKeys.get(newItemPosition);
                            return !refreshProfile || key != 18 && key != 20 && (key < 23 || key > 26);
                        }
                    }).dispatchUpdatesTo(listAdapter);
                }
            }
        }

        private int addRow(int key) {
            int position = rowCount++;
            rowKeys.add(key);
            return position;
        }

        private int getSettingRow(int settingId) {
            int position = -1;
            if (type == PAGE_MESSAGE) {
                if (settingId == SETTING_SHOW_SECONDS) position = timeWithSecondsSwitchRow;
                else if (settingId == SETTING_EDITED) position = pencilRow;
                else if (settingId == SETTING_FORWARD_DATE) position = originalDateRow;
                else if (settingId == SETTING_REPLY_BACKGROUND) position = replyBackgroundSwitchRow;
                else if (settingId == SETTING_REPLY_COLORS) position = replyColorSwitchRow;
                else if (settingId == SETTING_REPLY_EMOJI) position = replyEmojiSwitchRow;
            } else {
                if (settingId == SETTING_PROFILE_PREMIUM) position = premiumStatusSwitchRow;
                else if (settingId == SETTING_PROFILE_CHANNEL) position = channelPreviewSwitchRow;
                else if (settingId == SETTING_PROFILE_ID_DC) position = showDcIdSwitchRow;
                else if (settingId == SETTING_PROFILE_BIRTHDAY) position = birthdayPreviewSwitchRow;
                else if (settingId == SETTING_PROFILE_BUSINESS) position = businessPreviewSwitchRow;
                else if (settingId == SETTING_PROFILE_COLOR) position = profileBackgroundSwitchRow;
                else if (settingId == SETTING_PROFILE_EMOJI) position = profileEmojiSwitchRow;
            }
            return position;
        }

        private void scrollToSetting(int settingId) {
            clearSettingHighlight();
            if (listView == null) return;
            settingHighlight = new SettingsSearchHighlight(listView, () -> getSettingRow(settingId));
        }

        private void clearSettingHighlight() {
            if (settingHighlight != null) {
                settingHighlight.run();
                settingHighlight = null;
            }
        }

        private int getItemSetting(int position) {
            if (position < 0 || position >= rowCount) return 0;
            if (position == premiumStatusSwitchRow) return SETTING_PROFILE_PREMIUM;
            int first = type == PAGE_MESSAGE ? SETTING_SHOW_SECONDS : SETTING_PROFILE_CHANNEL;
            int last = type == PAGE_MESSAGE ? SETTING_FORWARD_DATE : SETTING_PROFILE_EMOJI;
            for (int id = first; id <= last; id++) {
                if (getSettingRow(id) == position) return id;
            }
            return 0;
        }

        public void updateColors() {
            listView.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
            if (type == PAGE_PROFILE && colorBar != null) {
                colorBar.setColor(resolveProfileColor(selectedColor), true);
            }
            if (messagesCellPreview != null) {
                messagesCellPreview.updateColors();
            }
            if (type == PAGE_PROFILE) {
                if (profileCard != null) profileCard.setColor(selectedColor, false);
                AndroidUtilities.forEachViews(listView, view -> {
                    if (view instanceof ProfileChannelCell) {
                        ((ProfileChannelCell) view).updateColors();
                    }
                });
            }
        }

    }

    private Theme.ResourcesProvider parentResourcesProvider;
    private final SparseIntArray currentColors = new SparseIntArray();
    private final MessageDrawable msgInDrawable, msgInDrawableSelected;

    public MessagesAndProfilesPreferencesActivity() {
        super();

        resourceProvider = new Theme.ResourcesProvider() {
            @Override
            public int getColor(int key) {
                int index = currentColors.indexOfKey(key);
                if (index >= 0) {
                    return currentColors.valueAt(index);
                }
                if (parentResourcesProvider != null) {
                    return parentResourcesProvider.getColor(key);
                }
                return Theme.getColor(key);
            }

            @Override
            public Drawable getDrawable(String drawableKey) {
                if (drawableKey.equals(Theme.key_drawable_msgIn)) {
                    return msgInDrawable;
                }
                if (drawableKey.equals(Theme.key_drawable_msgInSelected)) {
                    return msgInDrawableSelected;
                }
                if (parentResourcesProvider != null) {
                    return parentResourcesProvider.getDrawable(drawableKey);
                }
                return Theme.getThemeDrawable(drawableKey);
            }

            @Override
            public Paint getPaint(String paintKey) {
                return Theme.ResourcesProvider.super.getPaint(paintKey);
            }
        };
        msgInDrawable = new MessageDrawable(MessageDrawable.TYPE_TEXT, false, false, resourceProvider);
        msgInDrawableSelected = new MessageDrawable(MessageDrawable.TYPE_TEXT, false, true, resourceProvider);
    }

    @Override
    public void setResourceProvider(Theme.ResourcesProvider resourceProvider) {
        parentResourcesProvider = resourceProvider;
    }

    private boolean startAtProfile;
    private int initialSettingId;

    public MessagesAndProfilesPreferencesActivity startOnProfile() {
        this.startAtProfile = true;
        return this;
    }

    public MessagesAndProfilesPreferencesActivity openAtSetting(int settingId) {
        initialSettingId = settingId == SETTING_PREMIUM_STATUSES ? SETTING_PROFILE_PREMIUM : settingId;
        startAtProfile = initialSettingId >= 100;
        return this;
    }

    @Override
    public boolean onFragmentCreate() {
        profileClosed = false;
        getNotificationCenter().addWeakObserver(this, NotificationCenter.userInfoDidLoad);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.didReceiveNewMessages);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.replaceMessagesObjects);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.messagesDeleted);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.messageReceivedByServer);
        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override public int getBottomOffset(int tag) { return getBottomInset(); }
        });
        return super.onFragmentCreate();
    }

    private ViewPagerFixed viewPager;
    private ImageView backButton;
    private MessageProfileLayout.Tabs tabsView;
    private View initialSettingScrollHost;
    private Runnable initialSettingScroll;

    private void cancelInitialSettingScroll() {
        if (initialSettingScrollHost != null && initialSettingScroll != null) {
            initialSettingScrollHost.removeCallbacks(initialSettingScroll);
        }
        initialSettingScrollHost = null;
        initialSettingScroll = null;
        if (messagePage != null) messagePage.clearSettingHighlight();
        if (profilePage != null) profilePage.clearSettingHighlight();
    }

    @Override
    public org.telegram.ui.Components.AnimatedLinearLayout getInAppNotificationPanel() {
        if (profileClosed || isPaused() || fragmentView != contentView || viewPager == null
                || !(viewPager.getParent() instanceof FrameLayout body) || body.getParent() != contentView
                || !body.isAttachedToWindow() || !body.isShown()) return null;
        if (notificationInlinePanel == null || notificationInlinePanel.getParent() != body) {
            releaseInAppNotificationPanel();
            notificationInlinePanel = new app.nimarkogram.messenger.notifications.NotificationInlinePanel(this, body, viewPager);
        }
        return notificationInlinePanel;
    }

    @Override
    public View createView(Context context) {
        if (viewPager != null) {
            if (initialSettingId == 0) {
                startAtProfile = viewPager.getSelectionForRebind() == pagerPosition(PAGE_PROFILE);
            }
            viewPager.releasePageAnimations();
        }
        pagerRtl = LocaleController.isRTL;
        cancelInitialSettingScroll();
        setHasOwnBackground(true);
        actionBar.setCastShadows(false);
        actionBar.setVisibility(View.GONE);
        actionBar.setAllowOverlayTitle(false);
        actionBar.setAddToContainer(false);

        colorBar = new ColoredActionBar(context, resourceProvider) {
            private int lastButtonColor;

            @Override
            protected void onUpdateColor() {
                if (colorBar != this) return;
                updateLightStatusBar();
                int color = getActionBarButtonColor();
                if (backButton != null && color != lastButtonColor) {
                    lastButtonColor = color;
                    backButton.setColorFilter(new PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN));
                }
                if (tabsView != null) {
                    updateTabColors(tabsView);
                }
            }
        };

        readProfile(false);
        messagePage = new Page(context, PAGE_MESSAGE);
        profilePage = new Page(context, PAGE_PROFILE);
        colorBar.setColor(resolveProfileColor(profilePage.selectedColor), false);
        viewPager = new ViewPagerFixed(context) {
            @Override
            protected boolean canReverseManualScroll() { return true; }

            @Override
            protected boolean canGrabManualScroll() { return true; }

            @Override
            protected float getAvailableTranslationX() { return Math.max(1, getMeasuredWidth()); }

            @Override
            protected void onItemSelected(View currentPage, View oldPage, int position, int oldPosition) {
                super.onItemSelected(currentPage, oldPage, position, oldPosition);
                if (viewPager != this) return;
                if (position == pagerPosition(PAGE_PROFILE)) enterProfile();
                channelPreviewState.onPresentationChanged();
            }

            @Override
            public void onTabAnimationUpdate(boolean manual) {
                if (viewPager != this || tabsView == null) return;
                float position = getPositionVisibility(pagerPosition(PAGE_PROFILE));
                tabsView.setPosition(position);
                colorBar.setProgressToGradient(position);
            }
        };
        FrameLayout controls = new FrameLayout(context);
        tabsView = new MessageProfileLayout.Tabs(context, getString(R.string.Message), getString(R.string.UserColorTabProfile),
                tab -> viewPager.scrollToPosition(pagerPosition(tab)));
        controls.addView(tabsView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.MATCH_PARENT, Gravity.CENTER, 54, 0, 54, 0));

        backButton = new ImageView(context);
        backButton.setScaleType(ImageView.ScaleType.CENTER);
        backButton.setContentDescription(getString(R.string.AccDescrGoBack));
        backButton.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_actionBarDefaultSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        backButton.setImageResource(R.drawable.ic_ab_back);
        backButton.setOnClickListener(v -> {
            if (onBackPressed(true)) finishFragment();
        });
        backButton.setScaleX(LocaleController.isRTL ? -1f : 1f);
        controls.addView(backButton, LayoutHelper.createFrame(54, LayoutHelper.MATCH_PARENT,
                (LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP));

        FrameLayout body = new FrameLayout(context);
        body.addView(viewPager, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        contentView = new MessageProfileLayout(context, colorBar, controls, tabsView, backButton, body);
        fragmentView = contentView;
        contentView.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        contentView.setDividerColor(getThemedColor(Theme.key_divider));
        viewPager.setAdapter(new ViewPagerFixed.Adapter() {
            @Override
            public int getItemCount() { return 2; }

            @Override
            public View createView(int viewType) { return viewType == PAGE_PROFILE ? profilePage : messagePage; }

            @Override
            public int getItemViewType(int position) { return pagerPosition(position); }

            @Override
            public void bindView(View view, int position, int viewType) {
                if (view == profilePage) {
                    readProfile(false);
                    profilePage.updateRows(true);
                }
            }
        });
        int page = startAtProfile ? PAGE_PROFILE : PAGE_MESSAGE;
        if (startAtProfile) scheduleProfileUpdate();
        viewPager.setPosition(pagerPosition(page));
        tabsView.setPosition(page);
        colorBar.setProgressToGradient(page);
        colorBar.updateColors();
        onInsets(mSystemInsets.left, mSystemInsets.top, mSystemInsets.right, mSystemInsets.bottom);
        ViewCompat.setOnApplyWindowInsetsListener(contentView, this::onInsetsInternal);
        ViewCompat.requestApplyInsets(contentView);
        if (initialSettingId != 0) {
            final View openingView = contentView;
            final Page targetPage = startAtProfile ? profilePage : messagePage;
            final int targetSetting = initialSettingId;
            initialSettingScrollHost = openingView;
            initialSettingScroll = () -> {
                if (initialSettingScrollHost != openingView || contentView != openingView || isFinished) return;
                initialSettingScrollHost = null;
                initialSettingScroll = null;
                initialSettingId = 0;
                targetPage.scrollToSetting(targetSetting);
            };
            openingView.post(initialSettingScroll);
        }

        return contentView;
    }

    @Override
    public void onFragmentClosed() {
        super.onFragmentClosed();
    }

    @Override
    public void onPause() {
        cancelInitialSettingScroll();
        super.onPause();
        channelPreviewState.onPresentationChanged();
    }

    @Override
    public void onFragmentDestroy() {
        Bulletin.removeDelegate(this);
        profileClosed = true;
        if (viewPager != null) viewPager.releasePageAnimations();
        channelPreviewState.finish();
        AndroidUtilities.cancelRunOnUIThread(profileUpdate);
        getNotificationCenter().removeObserver(this, NotificationCenter.userInfoDidLoad);
        getNotificationCenter().removeObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().removeObserver(this, NotificationCenter.didReceiveNewMessages);
        getNotificationCenter().removeObserver(this, NotificationCenter.replaceMessagesObjects);
        getNotificationCenter().removeObserver(this, NotificationCenter.messagesDeleted);
        getNotificationCenter().removeObserver(this, NotificationCenter.messageReceivedByServer);
        fullUser = null;
        channelFetcher = null;
        cancelInitialSettingScroll();
        super.onFragmentDestroy();
        if (AppConfig.showSeconds != originalSeconds) {
            AndroidUtilities.runOnUIThread(() -> NotificationCenter.getGlobalInstance()
                    .postNotificationName(NotificationCenter.reloadInterface));
        }
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        return SimpleThemeDescription.createThemeDescriptions(this::updateColors,
                Theme.key_actionBarDefault,
                Theme.key_actionBarDefaultTitle,
                Theme.key_actionBarDefaultIcon,
                Theme.key_actionBarDefaultSelector,
                Theme.key_divider,
                Theme.key_windowBackgroundWhiteBlueText,
                Theme.key_windowBackgroundWhiteBlueIcon,
                Theme.key_windowBackgroundWhite,
                Theme.key_windowBackgroundWhiteBlackText,
                Theme.key_windowBackgroundWhiteGrayText2,
                Theme.key_listSelector,
                Theme.key_windowBackgroundGray,
                Theme.key_windowBackgroundWhiteGrayText4,
                Theme.key_text_RedRegular,
                Theme.key_windowBackgroundChecked,
                Theme.key_windowBackgroundCheckText,
                Theme.key_switchTrackBlue,
                Theme.key_switchTrackBlueChecked,
                Theme.key_switchTrackBlueThumb,
                Theme.key_switchTrackBlueThumbChecked
        );
    }

    @SuppressLint("NotifyDataSetChanged")
    private void updateColors() {
        contentView.setBackgroundColor(getThemedColor(Theme.key_windowBackgroundGray));
        contentView.setDividerColor(getThemedColor(Theme.key_divider));
        backButton.setBackground(Theme.createSelectorDrawable(getThemedColor(Theme.key_actionBarDefaultSelector), Theme.RIPPLE_MASK_CIRCLE_20DP));
        messagePage.updateColors();
        profilePage.updateColors();
        if (colorBar != null) {
            colorBar.updateColors();
        }
        setNavigationBarColor(getNavigationBarColor());
    }

    private static class ColoredActionBar extends View {

        private int defaultColor;
        private final Theme.ResourcesProvider resourcesProvider;

        public ColoredActionBar(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            defaultColor = Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider);
            setColor(null, false);
        }

        public void setColor(MessagesController.PeerColor peerColor, boolean animated) {
            isDefault = false;
            if (peerColor == null) {
                isDefault = true;
                color1 = color2 = Theme.getColor(Theme.key_actionBarDefault, resourcesProvider);
            } else {
                final boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
                color1 = peerColor.getBgColor1(isDark);
                color2 = peerColor.getBgColor2(isDark);
            }
            if (!animated) {
                color1Animated.set(color1, true);
                color2Animated.set(color2, true);
            }
            invalidate();
        }

        private float progressToGradient = 0;
        public void setProgressToGradient(float progress) {
            if (Math.abs(progressToGradient - progress) > 0.001f) {
                progressToGradient = progress;
                onUpdateColor();
                invalidate();
            }
        }

        public boolean isDefault;
        public int color1, color2;
        private final AnimatedColor color1Animated = new AnimatedColor(this, 350, CubicBezierInterpolator.EASE_OUT_QUINT);
        private final AnimatedColor color2Animated = new AnimatedColor(this, 350, CubicBezierInterpolator.EASE_OUT_QUINT);

        private int backgroundGradientColor1, backgroundGradientColor2, backgroundGradientWidth, backgroundGradientHeight;
        private RadialGradient backgroundGradient;
        private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        protected void onUpdateColor() {

        }

        @Override
        protected void dispatchDraw(@NonNull Canvas canvas) {
            if (getWidth() == 0 || getHeight() == 0) return;
            final int color1 = color1Animated.set(this.color1);
            final int color2 = color2Animated.set(this.color2);
            if (backgroundGradient == null || backgroundGradientColor1 != color1 || backgroundGradientColor2 != color2 || backgroundGradientWidth != getWidth() || backgroundGradientHeight != getHeight()) {
                backgroundGradientWidth = getWidth();
                backgroundGradientHeight = getHeight();
                backgroundGradient = new RadialGradient(
                    backgroundGradientWidth / 2f, backgroundGradientHeight * 0.40f,
                    distance(0, 0, backgroundGradientWidth, backgroundGradientHeight) * 0.75f,
                    new int[] { backgroundGradientColor2 = color2, backgroundGradientColor1 = color1 },
                    new float[] { 0, 1 },
                    Shader.TileMode.CLAMP
                );
                backgroundPaint.setShader(backgroundGradient);
                onUpdateColor();
            }
            if (progressToGradient < 1) {
                canvas.drawColor(defaultColor);
            }
            if (progressToGradient > 0) {
                backgroundPaint.setAlpha((int) (0xFF * progressToGradient));
                canvas.drawRect(0, 0, getWidth(), getHeight(), backgroundPaint);
            }
        }



        public void updateColors() {
            defaultColor = Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider);
            onUpdateColor();
            invalidate();
        }

        public int getColor() {
            return ColorUtils.blendARGB(defaultColor, ColorUtils.blendARGB(color1Animated.get(), color2Animated.get(), .75f), progressToGradient);
        }

        void updateTabColors(MessageProfileLayout.Tabs tabs) {
            int header = ColorUtils.setAlphaComponent(getColor(), 255);
            int track = Theme.getColor(Theme.key_windowBackgroundWhite, resourcesProvider);
            int pill = defaultColor;
            int normal = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
            int selected = Theme.getColor(Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
            if (!isDefault && progressToGradient > 0f) {
                int profileColor = ColorUtils.blendARGB(color1Animated.get(), color2Animated.get(), .75f);
                int tint = AndroidUtilities.computePerceivedBrightness(profileColor) > .721f
                        ? Theme.getColor(Theme.key_windowBackgroundWhiteBlueIcon, resourcesProvider)
                        : Theme.adaptHSV(profileColor, .08f, -.08f);
                tint = MessageProfileLayout.Tabs.tabInk(tint, Color.WHITE);
                track = ColorUtils.blendARGB(track, tint, progressToGradient);
                pill = ColorUtils.blendARGB(pill, Color.WHITE, progressToGradient);
                normal = ColorUtils.blendARGB(normal, Color.WHITE, progressToGradient);
                selected = ColorUtils.blendARGB(selected, tint, progressToGradient);
            }
            track = ColorUtils.compositeColors(track, header);
            tabs.setColors(track, ColorUtils.compositeColors(pill, track), normal, selected);
        }

        public int getActionBarButtonColor() {
            return MessageProfileLayout.readableColor(Theme.getColor(Theme.key_actionBarDefaultIcon, resourcesProvider), getColor());
        }
    }

    private class ProfilePreviewCard extends FrameLayout {
        private final ColoredActionBar backdrop;
        private final ProfilePreview preview;

        ProfilePreviewCard(Context context) {
            super(context);
            setLayoutParams(new RecyclerView.LayoutParams(LayoutHelper.MATCH_PARENT, dp(184)));
            setBackground(Theme.createRoundRectDrawable(dp(16), Color.TRANSPARENT));
            setClipToOutline(true);
            backdrop = new ColoredActionBar(context, resourceProvider);
            backdrop.setProgressToGradient(1f);
            addView(backdrop, LayoutHelper.createFrameMatchParent());
            preview = new ProfilePreview(context, currentAccount, resourceProvider);
            addView(preview, LayoutHelper.createFrameMatchParent());
        }

        void setColor(int colorId, boolean animated) {
            MessagesController.PeerColor color = resolveProfileColor(colorId);
            backdrop.setColor(color, animated);
            preview.setColor(color, animated);
        }

        void bind(int color, long emoji) {
            preview.bindUser();
            setColor(color, false);
            preview.setEmoji(emoji, false);
            preview.updatePremiumStatus(false);
        }
    }

    static class PreviewNameRow extends SimpleTextView {
        PreviewNameRow(Context context) {
            super(context);
            setWidthWrapContent(true);
            setRightDrawableOutside(true);
            setOutsideRightDrawableTextClipInset(0);
        }

        @Override
        protected int getOutsideRightDrawablesStartX(int textOffsetX) {
            return Math.max(0, getMeasuredWidth() - getRightDrawablesWidth());
        }
    }

    private class ProfilePreview extends FrameLayout {

        private final Theme.ResourcesProvider resourcesProvider;
        private final int previewAccount;
        private TLGen_User previewUser;

        protected final ImageReceiver imageReceiver = new ImageReceiver(this);
        protected final AvatarDrawable avatarDrawable = new AvatarDrawable();
        protected final SimpleTextView titleView, subtitleView;

        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable statusEmoji;
        private final AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable emoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(this, false, dp(20), AnimatedEmojiDrawable.CACHE_TYPE_ALERT_PREVIEW_STATIC);
        private final StoriesUtilities.StoryGradientTools storyGradient = new StoriesUtilities.StoryGradientTools(this, false);

        public ProfilePreview(Context context, int currentAccount, Theme.ResourcesProvider resourcesProvider) {
            super(context);

            this.resourcesProvider = resourcesProvider;
            this.previewAccount = currentAccount;

            titleView = new PreviewNameRow(context) {
                @Override
                protected void onAttachedToWindow() {
                    super.onAttachedToWindow();
                    statusEmoji.attach();
                }

                @Override
                protected void onDetachedFromWindow() {
                    super.onDetachedFromWindow();
                    statusEmoji.detach();
                }
            };
            statusEmoji = new AnimatedEmojiDrawable.SwapAnimatedEmojiDrawable(titleView, dp(24));
            titleView.setRightDrawableOnClick(v -> statusEmoji.play());
            titleView.setTextColor(0xFFFFFFFF);
            titleView.setTextSize(20);
            titleView.setTypeface(AndroidUtilities.bold());
            addView(titleView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 16, 0, 16, 40.33f));

            subtitleView = new SimpleTextView(context);
            subtitleView.setTextSize(14);
            subtitleView.setTextColor(0x80FFFFFF);
            subtitleView.setGravity(Gravity.CENTER_HORIZONTAL);
            addView(subtitleView, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM, 16, 0, 16, 20.66f));

            setWillNotDraw(false);
        }

        void bindUser() {
            previewUser = selfUser();
            CharSequence title;
            TLGen_User user = previewUser;
            title = user != null ? UserObject.getUserName(user) : getString(R.string.Loading);

            if (user != null) {
                avatarDrawable.setInfo(previewAccount, user);
                imageReceiver.setForUserOrChat(user, avatarDrawable);
            } else {
                avatarDrawable.setInfo(0, getString(R.string.AppName), null);
                imageReceiver.setImageBitmap(avatarDrawable);
            }
            try {
                title = Emoji.replaceEmoji(title, null, false);
            } catch (Exception ignore) {
            }

            titleView.setText(title);
        }

        void updatePremiumStatus(boolean animate) {
            boolean motion = app.nimarkogram.messenger.utils.ProfileAppearanceMotion.isEnabled();
            boolean animated = motion && animate && titleView.isAttachedToWindow();
            TLGen_User user = AppConfig.disablePremiumStatuses ? null : previewUser;
            Long docId = user == null ? null : UserObject.getEmojiStatusDocumentId(user.emoji_status);
            if (docId != null && docId != 0) {
                statusEmoji.set(docId, animated);
            } else {
                statusEmoji.set(user != null && user.premium
                        ? PremiumGradient.getInstance().premiumStarDrawableMini : null, animated);
            }
            statusEmoji.setParticles(motion && user != null && org.telegram.messenger.DialogObject.isEmojiStatusCollectible(user.emoji_status), animated);
            if (!motion && statusEmoji.hasPendingTransition()) statusEmoji.resetAnimation();
            updateStatusColor();
            if (titleView.getRightDrawable() != statusEmoji) titleView.setRightDrawable(statusEmoji);
            titleView.requestLayout();
            String status = previewUser == null ? "" : getString(R.string.Online);
            if (fullUser != null && UserObject.hasFallbackPhoto(fullUser)) {
                status = "";
            } else if (fullUser != null && fullUser.stars_rating != null && fullUser.stars_rating.stars < 0) {
                status = getString(R.string.StarRatingLevelNegative).toLowerCase(java.util.Locale.ROOT);
            }
            subtitleView.setText(status);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            emoji.attach();
            imageReceiver.onAttachedToWindow();
        }

        @Override
        protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            emoji.detach();
            imageReceiver.onDetachedFromWindow();
        }

        private int getThemedColor(int key) {
            return Theme.getColor(key, resourcesProvider);
        }

        private MessagesController.PeerColor peerColor;
        public void setColor(MessagesController.PeerColor peerColor, boolean animated) {
            this.peerColor = peerColor;
            final boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
            if (peerColor != null) {
                if (peerColor.patternColor != 0) {
                    emoji.setColor(peerColor.patternColor);
                } else {
                    emoji.setColor(adaptProfileEmojiColor(peerColor.getBgColor1(isDark)));
                }
                statusEmoji.setColor(ColorUtils.blendARGB(peerColor.getStoryColor1(Theme.isCurrentThemeDark()), 0xFFFFFFFF, 0.25f));
                final int accentColor = ColorUtils.blendARGB(peerColor.getStoryColor1(isDark), peerColor.getStoryColor2(isDark), .5f);
                if (!Theme.hasHue(getThemedColor(Theme.key_actionBarDefault))) {
                    subtitleView.setTextColor(accentColor);
                } else {
                    subtitleView.setTextColor(Theme.changeColorAccent(getThemedColor(Theme.key_actionBarDefault), accentColor, getThemedColor(Theme.key_avatar_subtitleInProfileBlue), isDark, accentColor));
                }
                titleView.setTextColor(Color.WHITE);
            } else {
                if (AndroidUtilities.computePerceivedBrightness(getThemedColor(Theme.key_actionBarDefault)) > .8f) {
                    emoji.setColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
                } else if (AndroidUtilities.computePerceivedBrightness(getThemedColor(Theme.key_actionBarDefault)) < .2f) {
                    emoji.setColor(Theme.multAlpha(getThemedColor(Theme.key_actionBarDefaultTitle), .5f));
                } else {
                    emoji.setColor(adaptProfileEmojiColor(getThemedColor(Theme.key_actionBarDefault)));
                }
                statusEmoji.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
                subtitleView.setTextColor(getThemedColor(Theme.key_actionBarDefaultSubtitle));
                titleView.setTextColor(getThemedColor(Theme.key_actionBarDefaultTitle));
            }

            storyGradient.setColor(peerColor, animated);
            invalidate();
        }

        private void updateStatusColor() {
            boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
            if (peerColor != null) {
                statusEmoji.setColor(ColorUtils.blendARGB(peerColor.getColor(1, resourcesProvider), peerColor.hasColor6(isDark) ? peerColor.getColor(4, resourcesProvider) : peerColor.getColor(2, resourcesProvider), .5f));
            } else {
                statusEmoji.setColor(Theme.getColor(Theme.key_profile_verifiedBackground, resourcesProvider));
            }
        }

        public void setEmoji(long docId, boolean animated) {
            if (docId == 0) emoji.set((Drawable) null, animated);
            else emoji.set(docId, animated);
            final boolean isDark = resourcesProvider != null ? resourcesProvider.isDark() : Theme.isCurrentThemeDark();
            if (peerColor != null) {
                if (peerColor.patternColor != 0) {
                    emoji.setColor(peerColor.patternColor);
                } else {
                    emoji.setColor(adaptProfileEmojiColor(peerColor.getBgColor1(isDark)));
                }
            } else if (AndroidUtilities.computePerceivedBrightness(getThemedColor(Theme.key_actionBarDefault)) > .8f) {
                emoji.setColor(getThemedColor(Theme.key_windowBackgroundWhiteBlueText));
            } else if (AndroidUtilities.computePerceivedBrightness(getThemedColor(Theme.key_actionBarDefault)) < .2f) {
                emoji.setColor(Theme.multAlpha(Theme.getColor(Theme.key_actionBarDefaultTitle), .5f));
            } else {
                emoji.setColor(adaptProfileEmojiColor(Theme.getColor(Theme.key_actionBarDefault)));
            }
            updateStatusColor();
            invalidate();
        }

        private final RectF rectF = new RectF();
        @Override
        protected void dispatchDraw(@NonNull Canvas canvas) {
            rectF.set(
                (getWidth() - dp(86)) / 2f,
                getHeight() - dp(82) - dp(86),
                (getWidth() + dp(86)) / 2f,
                getHeight() - dp(82)
            );

            StarGiftPatterns.drawProfileAnimatedPattern(
                canvas,
                emoji,
                getWidth(),
                getHeight(),
                1.0f,
                rectF,
                1.0f
            );

            int avatarRadius = Math.min((int) rectF.width() / 2, AppConfig.getAvatarCorners(rectF.width(), true));
            if (imageReceiver.getRoundRadius()[0] != avatarRadius) imageReceiver.setRoundRadius(avatarRadius);
            imageReceiver.setImageCoords(rectF);
            imageReceiver.draw(canvas);

            final float r = rectF.width() / 2f + dp(4);
            final float rr = avatarRadius + dp(4);
            canvas.drawRoundRect(
                rectF.centerX() - r,
                rectF.centerY() - r,
                rectF.centerX() + r,
                rectF.centerY() + r,
                rr, rr,
                storyGradient.getPaint(rectF)
            );

            super.dispatchDraw(canvas);
        }
    }

    public int adaptProfileEmojiColor(int color) {
        final boolean isDark = AndroidUtilities.computePerceivedBrightness(color) < .2f;
        return Theme.adaptHSV(color, +.5f, isDark ? +.28f : -.28f);
    }

    public int processColor(int color) {
        return color;
    }

    @Override
    public boolean isLightStatusBar() {
        if (colorBar == null) {
            return super.isLightStatusBar();
        }
        return MessageProfileLayout.readableColor(Color.WHITE, colorBar.getColor()) == Color.BLACK;
    }

    public void updateLightStatusBar() {
        if (getParentActivity() == null) return;
        AndroidUtilities.setLightStatusBar(getParentActivity().getWindow(), isLightStatusBar());
    }

    @Override
    public boolean isActionBarCrossfadeEnabled() {
        return false;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false;
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        if (contentView != null) contentView.setSafeArea(left, top, right);
        if (messagePage != null) messagePage.setBottomInset(bottom);
        if (profilePage != null) profilePage.setBottomInset(bottom);
    }

}
