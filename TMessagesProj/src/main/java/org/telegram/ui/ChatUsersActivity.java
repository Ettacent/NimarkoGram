/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.ui;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;
import static org.telegram.ui.bots.AffiliateProgramFragment.percents;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.SparseIntArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;
import androidx.collection.LongSparseArray;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.AnimationNotificationsLocker;
import org.telegram.messenger.BotWebViewVibrationEffect;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.SimpleActionBarDoneButton;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ActionBar.ThemeDescription;
import org.telegram.ui.Adapters.SearchAdapterHelper;
import org.telegram.ui.Cells.CheckBoxCell;
import org.telegram.ui.Cells.GraySectionCell;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.LoadingCell;
import org.telegram.ui.Cells.ManageChatTextCell;
import org.telegram.ui.Cells.ManageChatUserCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.SlideIntChooseView;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextCheckCell2;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.FlickerLoadingView;
import org.telegram.ui.Components.GigagroupConvertAlert;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ForegroundColorSpanThemable;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.ListContentReveal;
import org.telegram.ui.Components.RadialProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.SlideChooseView;
import org.telegram.ui.Components.StickerEmptyView;
import org.telegram.ui.Components.UndoView;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import app.nimarkogram.messenger.utils.UiAnimationClock;
public class ChatUsersActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int VIEW_TYPE_INNER_CHECK = 13;
    private static final int VIEW_TYPE_EXPANDABLE_SWITCH = 14;
    private static final int VIEW_TYPE_NOT_RESTRICT_BOOSTERS_SLIDER = 15;
    private static final int VIEW_TYPE_CHECK = 16;
    private static final int VIEW_TYPE_SLIDER = 17;

    private ListAdapter listViewAdapter;
    private StickerEmptyView emptyView;
    private RecyclerListView listView;
    private LinearLayoutManager layoutManager;
    private SearchAdapter searchListViewAdapter;
    private ActionBarMenuItem searchItem;
    private SimpleActionBarDoneButton doneItem;
    private ActionBarMenuItem retryItem;
    private UndoView undoView;

    private TLGen_Chat currentChat;
    private TLGen_ChatFull info;
    private boolean isChannel, isCommunity, isForum;

    private String initialBannedRights;
    private TLRPC.TL_chatBannedRights defaultBannedRights = new TLRPC.TL_chatBannedRights();
    private ArrayList<TLObject> participants = new ArrayList<>();
    private ArrayList<TLObject> bots = new ArrayList<>();
    private ArrayList<TLObject> contacts = new ArrayList<>();
    private boolean botsEndReached;
    private boolean contactsEndReached;
    private LongSparseArray<TLObject> participantsMap = new LongSparseArray<>();
    private LongSparseArray<TLObject> botsMap = new LongSparseArray<>();
    private LongSparseArray<TLObject> contactsMap = new LongSparseArray<>();
    private long chatId;
    private int type;
    private boolean transfer;
    private boolean loadingUsers;
    private boolean participantsRefreshPending;
    private boolean firstLoaded;
    private boolean participantsLoadFailed;
    private boolean participantsEndReached;
    private int participantsOffset;
    private int lastParticipantsPageOffset = -1;
    private Runnable participantsViewportCheck;
    private boolean participantsDestroyed;
    private Runnable pendingParticipantsResponse;
    private final LongSparseArray<TLGen_User> pendingParticipantAdditions = new LongSparseArray<>();
    private boolean applyingParticipantsUpdates;
    private boolean batchingParticipantsUpdates;
    private final Runnable applyPendingParticipantsResponse = () -> {
        if (participantsDestroyed || isFinished || applyingParticipantsUpdates
                || pendingParticipantsResponse == null && pendingParticipantAdditions.size() == 0) return;
        if (listView != null && (listView.isTouchInteractionActive() || listView.getScrollState() != RecyclerView.SCROLL_STATE_IDLE)) return;
        if (listView != null && (listView.isComputingLayout()
                || listView.isAttachedToWindow() && listView.hasPendingAdapterUpdates())) {
            listView.postOnAnimation(this.applyPendingParticipantsResponse);
            return;
        }
        Runnable response = pendingParticipantsResponse;
        pendingParticipantsResponse = null;
        DiffCallback savedState = response != null && pendingParticipantAdditions.size() > 0
                && firstLoaded && listViewAdapter != null ? saveState() : null;
        applyingParticipantsUpdates = true;
        batchingParticipantsUpdates = savedState != null;
        try {
            if (response != null) response.run();
            applyPendingParticipantAdditions();
        } finally {
            batchingParticipantsUpdates = false;
            applyingParticipantsUpdates = false;
            if (savedState != null) updateListAnimated(savedState);
        }
        if (participantsRefreshPending && !loadingUsers) {
            participantsRefreshPending = false;
            loadChatParticipants(0, 200);
        }
    };
    private void queueParticipantAddition(TLGen_User user) {
        if (participantsDestroyed || isFinished || user == null) return;
        pendingParticipantAdditions.put(user.id, user);
        applyPendingParticipantsResponse.run();
    }
    private void applyPendingParticipantAdditions() {
        if (participantsDestroyed || isFinished || pendingParticipantAdditions.size() == 0) return;
        DiffCallback savedState = saveState();
        ArrayList<TLObject> array = contactsMap.size() != 0 ? contacts : participants;
        LongSparseArray<TLObject> map = contactsMap.size() != 0 ? contactsMap : participantsMap;
        boolean changed = false;
        for (int i = 0; i < pendingParticipantAdditions.size(); i++) {
            TLGen_User user = pendingParticipantAdditions.valueAt(i);
            if (participantsMap.get(user.id) != null || contactsMap.get(user.id) != null || botsMap.get(user.id) != null) continue;
            TLObject participant;
            if (ChatObject.isChannel(currentChat)) {
                TLRPC.TL_channelParticipant channelParticipant = new TLRPC.TL_channelParticipant();
                channelParticipant.inviter_id = getUserConfig().getClientUserId();
                channelParticipant.peer = new TLGen_Peer_peerUser();
                channelParticipant.peer.user_id = user.id;
                channelParticipant.date = getConnectionsManager().getCurrentTime();
                participant = channelParticipant;
            } else {
                TLRPC.ChatParticipant chatParticipant = new TLRPC.TL_chatParticipant();
                chatParticipant.user_id = user.id;
                chatParticipant.inviter_id = getUserConfig().getClientUserId();
                participant = chatParticipant;
            }
            array.add(0, participant);
            map.put(user.id, participant);
            changed = true;
        }
        pendingParticipantAdditions.clear();
        if (changed) {
            if (array == participants) sortAdmins(participants);
            updateListAnimated(savedState);
        }
    }
    private static final WeakHashMap<TLGen_ChatFull, CachedAdminList> cachedAdminLists = new WeakHashMap<>();
    private static final int MAX_CACHED_ADMIN_LISTS = 16;
    private long participantsOwnerUserId;

    private static final class CachedAdminList {
        final int account, adminsCount, offset;
        final long userId, chatId;
        final ArrayList<TLObject> participants;

        CachedAdminList(int account, long userId, long chatId, int adminsCount, int offset, ArrayList<TLObject> participants) {
            this.account = account;
            this.userId = userId;
            this.chatId = chatId;
            this.adminsCount = adminsCount;
            this.offset = offset;
            this.participants = new ArrayList<>(participants);
        }
    }

    private final ListContentReveal searchReveal = new ListContentReveal();
    private int participantLoadingPhase;
    private final Rect contentVisibleRect = new Rect();
    private final Runnable contentRevealResume = () -> wakeListContentReveal(listView);
    private boolean listPresentationVisible;
    private boolean pendingParticipantListAppearance;
    private boolean participantListOpening;
    private float participantListOpeningProgress;
    private boolean participantListAppearanceRunning;
    private int searchFadeFrom;

    private LongSparseArray<TLGen_GroupCallParticipant> ignoredUsers;

    private int permissionsSectionRow;
    private int sendMessagesRow;
    private int sendMediaRow;
    private int sendMediaPhotosRow;
    private int sendMediaVideosRow;
    private int sendMediaStickerGifsRow;
    private int sendMediaMusicRow;
    private int sendMediaFilesRow;
    private int sendMediaVoiceMessagesRow;
    private int sendMediaVideoMessagesRow;
    private int sendMediaEmbededLinksRow;
    private int sendPollsRow;

    private int sendStickersRow;
    private int embedLinksRow;
    private int changeInfoRow;
    private int addUsersRow;
    private int pinMessagesRow;
    private int editTagRow;
    private int sendReactionsRow;
    private int manageTopicsRow;
    private int manageLinkedPeersRow;

    private int payRow;
    private int payInfoRow;
    private int priceHeaderRow;
    private int priceRow;
    private int priceInfoRow;

    private int gigaHeaderRow;
    private int gigaConvertRow;
    private int gigaInfoRow;

    private int recentActionsRow;
    private boolean antiSpamToggleLoading;
    private int antiSpamRow;
    private int antiSpamInfoRow;
    private int addNewRow;
    private int addNew2Row;
    private int removedUsersRow;
    private int addNewSectionRow;
    private int restricted1SectionRow;
    private int participantsStartRow;
    private int participantsEndRow;
    private int participantsDividerRow;
    private int participantsDivider2Row;
    private boolean hideMembersToggleLoading;
    private int hideMembersRow;
    private int hideMembersInfoRow;
    private int tagsRow;
    private int tagsInfoRow;

    private int slowmodeRow;
    private int slowmodeSelectRow;
    private int slowmodeInfoRow;
    private int dontRestrictBoostersRow;
    private int dontRestrictBoostersInfoRow;
    private int dontRestrictBoostersSliderRow;

    private int contactsHeaderRow;
    private int contactsStartRow;
    private int contactsEndRow;
    private int botHeaderRow;
    private int botStartRow;
    private int botEndRow;
    private int membersHeaderRow;
    private int loadingProgressRow;

    private int participantsInfoRow;
    private int blockedEmptyRow;
    private int rowCount;
    private int selectType;
    private int loadingUserCellRow;
    private int loadingHeaderRow;

    private int signMessagesRow;
    private int signMessagesProfilesRow;
    private int signMessagesInfoRow;

    private boolean sendMediaExpanded;

    private ChatUsersActivityDelegate delegate;

    private boolean needOpenSearch;

    private boolean searching;

    private int selectedSlowmode;
    private int initialSlowmode;
    private boolean isEnabledNotRestrictBoosters;
    private int notRestrictBoosters;

    private boolean initialSignatures;
    private boolean initialProfiles;
    private boolean signatures, profiles;

    private final static int search_button = 0;
    private final static int done_button = 1;
    private final static int retry_button = 2;

    public final static int TYPE_BANNED = 0;
    public final static int TYPE_ADMIN = 1;
    public final static int TYPE_USERS = 2;
    public final static int TYPE_KICKED = 3;
    public final static int TYPE_ADMIN_AND_USERS = 4;

    public final static int SELECT_TYPE_MEMBERS = 0; // "Subscribers" / "Members"
    public final static int SELECT_TYPE_ADMIN = 1; // "Add Admin"
    public final static int SELECT_TYPE_BLOCK = 2; // "Remove User"
    public final static int SELECT_TYPE_EXCEPTION = 3; // "Add Exception"

    private boolean initialEnablePrice;
    private boolean enablePrice;
    private long initialStarsPrice = 10;
    private long starsPrice = 10;

    private boolean openTransitionStarted;
    private FlickerLoadingView flickerLoadingView;
    private View progressBar;

    public interface ChatUsersActivityDelegate {
        default void didAddParticipantToList(long uid, TLObject participant) {

        }

        default void didChangeOwner(TLGen_User user) {

        }

        default void didSelectUser(long uid) {

        }

        default void didKickParticipant(long userId) {

        }
        default void didRemoveParticipantFromList(long uid) {
        }
    }

    public ChatUsersActivity(Bundle args) {
        super(args);
        chatId = arguments.getLong("chat_id");
        type = arguments.getInt("type");
        transfer = arguments.getBoolean("transfer");
        needOpenSearch = arguments.getBoolean("open_search");
        selectType = arguments.getInt("selectType");
        currentChat = getMessagesController().getChat(chatId);
        if (currentChat != null && currentChat.default_banned_rights != null) {
            defaultBannedRights.view_messages = currentChat.default_banned_rights.view_messages;
            defaultBannedRights.send_stickers = currentChat.default_banned_rights.send_stickers;
            defaultBannedRights.send_media = currentChat.default_banned_rights.send_media;
            defaultBannedRights.embed_links = currentChat.default_banned_rights.embed_links;
            defaultBannedRights.send_messages = currentChat.default_banned_rights.send_messages;
            defaultBannedRights.send_games = currentChat.default_banned_rights.send_games;
            defaultBannedRights.send_inline = currentChat.default_banned_rights.send_inline;
            defaultBannedRights.send_gifs = currentChat.default_banned_rights.send_gifs;
            defaultBannedRights.pin_messages = currentChat.default_banned_rights.pin_messages;
            defaultBannedRights.edit_rank = currentChat.default_banned_rights.edit_rank;
            defaultBannedRights.send_reactions = currentChat.default_banned_rights.send_reactions;
            defaultBannedRights.send_polls = currentChat.default_banned_rights.send_polls;
            defaultBannedRights.invite_users = currentChat.default_banned_rights.invite_users;
            defaultBannedRights.manage_topics = currentChat.default_banned_rights.manage_topics;
            defaultBannedRights.change_info = currentChat.default_banned_rights.change_info;
            defaultBannedRights.manage_linked_peers = currentChat.default_banned_rights.manage_linked_peers;
            defaultBannedRights.send_photos = currentChat.default_banned_rights.send_photos;
            defaultBannedRights.send_videos = currentChat.default_banned_rights.send_videos;
            defaultBannedRights.send_roundvideos = currentChat.default_banned_rights.send_roundvideos;
            defaultBannedRights.send_audios = currentChat.default_banned_rights.send_audios;
            defaultBannedRights.send_voices = currentChat.default_banned_rights.send_voices;
            defaultBannedRights.send_docs = currentChat.default_banned_rights.send_docs;
            defaultBannedRights.send_plain = currentChat.default_banned_rights.send_plain;
            if (!defaultBannedRights.send_media && defaultBannedRights.send_docs && defaultBannedRights.send_voices &&  defaultBannedRights.send_audios && defaultBannedRights.send_roundvideos && defaultBannedRights.send_videos && defaultBannedRights.send_photos) {
                defaultBannedRights.send_photos = false;
                defaultBannedRights.send_videos = false;
                defaultBannedRights.send_roundvideos = false;
                defaultBannedRights.send_audios = false;
                defaultBannedRights.send_voices = false;
                defaultBannedRights.send_docs = false;
            }
        }
        initialBannedRights = ChatObject.getBannedRightsString(defaultBannedRights);
        isCommunity = ChatObject.isCommunity(currentChat);
        isChannel = ChatObject.isChannel(currentChat) && !currentChat.megagroup && !isCommunity;
        isForum = ChatObject.isForum(currentChat);
        if (currentChat != null) {
            initialSignatures = signatures = currentChat.signatures;
            initialProfiles = profiles = currentChat.signature_profiles;
        }

    }

    private void updateRows() {
        currentChat = getMessagesController().getChat(chatId);
        if (currentChat == null) {
            return;
        }
        recentActionsRow = -1;
        antiSpamRow = -1;
        antiSpamInfoRow = -1;
        addNewRow = -1;
        addNew2Row = -1;
        hideMembersRow = -1;
        hideMembersInfoRow = -1;
        tagsRow = -1;
        tagsInfoRow = -1;
        addNewSectionRow = -1;
        restricted1SectionRow = -1;
        participantsStartRow = -1;
        participantsDividerRow = -1;
        participantsDivider2Row = -1;
        gigaInfoRow = -1;
        gigaConvertRow = -1;
        gigaHeaderRow = -1;
        participantsEndRow = -1;
        participantsInfoRow = -1;
        signMessagesRow = -1;
        signMessagesProfilesRow = -1;
        signMessagesInfoRow = -1;
        blockedEmptyRow = -1;
        permissionsSectionRow = -1;
        sendMessagesRow = -1;
        sendMediaRow = -1;
        sendStickersRow = -1;
        sendPollsRow = -1;
        embedLinksRow = -1;
        addUsersRow = -1;
        manageLinkedPeersRow = -1;
        manageTopicsRow = -1;
        pinMessagesRow = -1;
        editTagRow = -1;
        sendReactionsRow = -1;
        changeInfoRow = -1;
        removedUsersRow = -1;
        contactsHeaderRow = -1;
        contactsStartRow = -1;
        contactsEndRow = -1;
        botHeaderRow = -1;
        botStartRow = -1;
        botEndRow = -1;
        membersHeaderRow = -1;
        slowmodeRow = -1;
        slowmodeSelectRow = -1;
        slowmodeInfoRow = -1;
        dontRestrictBoostersRow = -1;
        dontRestrictBoostersInfoRow = -1;
        dontRestrictBoostersSliderRow = -1;
        loadingProgressRow = -1;
        loadingUserCellRow = -1;
        loadingHeaderRow = -1;
        sendMediaPhotosRow = -1;
        sendMediaVideosRow = -1;
        sendMediaStickerGifsRow = -1;
        sendMediaMusicRow = -1;
        sendMediaFilesRow = -1;
        sendMediaVoiceMessagesRow = -1;
        sendMediaVideoMessagesRow = -1;
        sendMediaEmbededLinksRow = -1;
        payRow = -1;
        payInfoRow = -1;
        priceHeaderRow = -1;
        priceRow = -1;
        priceInfoRow = -1;

        rowCount = 0;
        if (type == TYPE_KICKED) {
            permissionsSectionRow = rowCount++;

            if (!isCommunity) {
                sendMessagesRow = rowCount++;
                sendMediaRow = rowCount++;
                if (sendMediaExpanded) {
                    sendMediaPhotosRow = rowCount++;
                    sendMediaVideosRow = rowCount++;
                    sendMediaStickerGifsRow = rowCount++;
                    sendMediaMusicRow = rowCount++;
                    sendMediaFilesRow = rowCount++;
                    sendMediaVoiceMessagesRow = rowCount++;
                    sendMediaVideoMessagesRow = rowCount++;
                    sendMediaEmbededLinksRow = rowCount++;
                    sendPollsRow = rowCount++;
                    sendReactionsRow = rowCount++;
                }
                addUsersRow = rowCount++;
                pinMessagesRow = rowCount++;
                editTagRow = rowCount++;
            }
            changeInfoRow = rowCount++;
            if (isCommunity) {
                manageLinkedPeersRow = rowCount++;
            } else if (isForum) {
                manageTopicsRow = rowCount++;
            }

            if (ChatObject.isChannel(currentChat) && currentChat.creator && currentChat.megagroup && !currentChat.gigagroup && !isCommunity) {
                int count = Math.max(currentChat.participants_count, info != null ? info.participants_count : 0);
                if (count >= getMessagesController().maxMegagroupCount - 1000) {
                    participantsDivider2Row = rowCount++;
                    gigaHeaderRow = rowCount++;
                    gigaConvertRow = rowCount++;
                    gigaInfoRow = rowCount++;
                }
            }

            if (info != null && info.paid_messages_available && !isCommunity && ChatObject.canUserDoAction(currentChat, ChatObject.ACTION_BLOCK_USERS) && (ChatObject.isChannel(currentChat) || currentChat != null && currentChat.creator)) {
                if (participantsDivider2Row == -1) {
                    participantsDivider2Row = rowCount++;
                }
                payRow = rowCount++;
                payInfoRow = rowCount++;
                if (enablePrice) {
                    priceHeaderRow = rowCount++;
                    priceRow = rowCount++;
                    priceInfoRow = rowCount++;
                }
            }

            if (!isCommunity && (!ChatObject.isChannel(currentChat) && currentChat.creator || currentChat.megagroup && !currentChat.gigagroup && ChatObject.canBlockUsers(currentChat))) {
                if (participantsDivider2Row == -1) {
                    participantsDivider2Row = rowCount++;
                }
                slowmodeRow = rowCount++;
                slowmodeSelectRow = rowCount++;
                slowmodeInfoRow = rowCount++;
            }

            if (isNotRestrictBoostersVisible() && !isCommunity) {
                if (participantsDivider2Row == -1) {
                    participantsDivider2Row = rowCount++;
                }
                dontRestrictBoostersRow = rowCount++;
                if (isEnabledNotRestrictBoosters) {
                    dontRestrictBoostersSliderRow = rowCount++;
                }
                dontRestrictBoostersInfoRow = rowCount++;
            }

            if (ChatObject.isChannel(currentChat) && !isCommunity) {
                if (participantsDivider2Row == -1) {
                    participantsDivider2Row = rowCount++;
                }
                removedUsersRow = rowCount++;
            }
            if (slowmodeInfoRow == -1 && gigaHeaderRow == -1 || removedUsersRow != -1) {
                participantsDividerRow = rowCount++;
            }
            if (ChatObject.canBlockUsers(currentChat) && !isCommunity && getParticipantsCount() > 1 && (ChatObject.isChannel(currentChat) || currentChat.creator)) {
                addNewRow = rowCount++;
            }

            if (!(loadingUsers && !firstLoaded)) {
                if (!participants.isEmpty()) {
                    participantsStartRow = rowCount;
                    rowCount += participants.size();
                    participantsEndRow = rowCount;
                }
                if (addNewRow != -1 || participantsStartRow != -1) {
                    addNewSectionRow = rowCount++;
                }
            }
        } else if (type == TYPE_BANNED) {
            if (ChatObject.canBlockUsers(currentChat)) {
                addNewRow = rowCount++;
                if (!participants.isEmpty() || (loadingUsers && !firstLoaded && (info != null && info.kicked_count > 0))) {
                    participantsInfoRow = rowCount++;
                }
            }
            if (!(loadingUsers && !firstLoaded)) {
                if (!participants.isEmpty()) {
                    restricted1SectionRow = rowCount++;
                    participantsStartRow = rowCount;
                    rowCount += participants.size();
                    participantsEndRow = rowCount;
                }
                if (participantsStartRow != -1) {
                    if (participantsInfoRow == -1) {
                        participantsInfoRow = rowCount++;
                    } else {
                        addNewSectionRow = rowCount++;
                    }
                } else if (firstLoaded && !participantsLoadFailed) {
                    //restricted1SectionRow = rowCount++;
                    blockedEmptyRow = rowCount++;
                }
            }
        } else if (type == TYPE_ADMIN) {
            if (!transfer && ChatObject.isChannel(currentChat) && currentChat.megagroup && !currentChat.gigagroup && (info == null || info.participants_count <= 200 || !isChannel && info.can_set_stickers)) {
//                recentActionsRow = rowCount++;
                if (ChatObject.hasAdminRights(currentChat)) {
                    antiSpamRow = rowCount++;
                    antiSpamInfoRow = rowCount++;
                } else {
                    addNewSectionRow = rowCount++;
                }
            }

            if (ChatObject.canAddAdmins(currentChat)) {
                addNewRow = rowCount++;
            }
            if (!(loadingUsers && !firstLoaded)) {
                if (!participants.isEmpty()) {
                    participantsStartRow = rowCount;
                    rowCount += participants.size();
                    participantsEndRow = rowCount;
                }
                if (!isCommunity) {
                    participantsInfoRow = rowCount++;
                }
            }
            if (!transfer && ChatObject.isChannelAndNotMegaGroup(currentChat) && ChatObject.hasAdminRights(currentChat) && !isCommunity) {
                signMessagesRow = rowCount++;
                if (signatures) {
                    signMessagesProfilesRow = rowCount++;
                    signMessagesInfoRow = rowCount++;
                } else {
                    signMessagesInfoRow = rowCount++;
                }
            }
        } else if (type == TYPE_USERS) {
            if (ChatObject.isChannel(currentChat)) {
                if (!ChatObject.isChannelAndNotMegaGroup(currentChat) && !needOpenSearch) {
                    hideMembersRow = rowCount++;
                    hideMembersInfoRow = rowCount++;
                }
            }
//            if (currentChat != null && !ChatObject.isChannelAndNotMegaGroup(currentChat) && (currentChat.creator || ChatObject.hasAdminRights(currentChat) && ChatObject.canChangeChatInfo(currentChat))) {
//                tagsRow = rowCount++;
//                tagsInfoRow = rowCount++;
//            }
            if (selectType == SELECT_TYPE_MEMBERS && ChatObject.canAddUsers(currentChat)) {
                addNewRow = rowCount++;
            }
            if (selectType == SELECT_TYPE_MEMBERS && ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_INVITE)) {
                addNew2Row = rowCount++;
            }
            if (!(loadingUsers && !firstLoaded)) {
                boolean hasAnyOther = false;
                if (!contacts.isEmpty()) {
                    contactsHeaderRow = rowCount++;
                    contactsStartRow = rowCount;
                    rowCount += contacts.size();
                    contactsEndRow = rowCount;
                    hasAnyOther = true;
                }
                if (!bots.isEmpty()) {
                    botHeaderRow = rowCount++;
                    botStartRow = rowCount;
                    rowCount += bots.size();
                    botEndRow = rowCount;
                    hasAnyOther = true;
                }
                if (!participants.isEmpty()) {
                    if (hasAnyOther) {
                        membersHeaderRow = rowCount++;
                    }
                    participantsStartRow = rowCount;
                    rowCount += participants.size();
                    participantsEndRow = rowCount;
                }
                if (rowCount != 0) {
                    participantsInfoRow = rowCount++;
                }
            }
        }
    }

    @Override
    public boolean onFragmentCreate() {
        super.onFragmentCreate();
        participantsOwnerUserId = getUserConfig().getClientUserId();
        restoreCachedAdministrators();
        getNotificationCenter().addWeakObserver(this, NotificationCenter.chatInfoDidLoad);
        getNotificationCenter().addWeakObserver(this, NotificationCenter.dialogDeleted);
        loadChatParticipants(0, 200);
        return true;
    }

    @Override
    public void onFragmentDestroy() {
        rememberCachedAdministrators();
        participantsDestroyed = true;
        suspendListContentReveal();
        searchReveal.finish();
        UiAnimationClock.setResumeCallback(contentRevealResume, false);
        pendingParticipantsResponse = null;
        pendingParticipantAdditions.clear();
        if (listView != null) listView.removeCallbacks(applyPendingParticipantsResponse);
        cancelParticipantsViewportCheck();
        super.onFragmentDestroy();
        if (searchListViewAdapter != null) {
            searchListViewAdapter.cancelSearch();
        }
        getNotificationCenter().removeObserver(this, NotificationCenter.chatInfoDidLoad);
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogDeleted);
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        cancelParticipantsViewportCheck();
        UiAnimationClock.setResumeCallback(contentRevealResume, false);
        searchReveal.finish();
        listPresentationVisible = false;
        setHasOwnBackground(true);
        searching = false;

        simpleActionBar.setBackButtonImage(R.drawable.ic_ab_back);
        if (type == TYPE_KICKED) {
            simpleActionBar.setTitle(getString("ChannelPermissions", R.string.ChannelPermissions));
        } else if (type == TYPE_BANNED) {
            simpleActionBar.setTitle(getString("ChannelBlacklist", R.string.ChannelBlacklist));
        } else if (type == TYPE_ADMIN) {
            simpleActionBar.setTitle(getString(R.string.ChannelAdministrators));
        } else if (type == TYPE_USERS) {
            if (selectType == SELECT_TYPE_MEMBERS) {
                if (isChannel) {
                    simpleActionBar.setTitle(getString(R.string.ChannelSubscribers));
                } else {
                    simpleActionBar.setTitle(getString("ChannelMembers", R.string.ChannelMembers));
                }
            } else {
                if (selectType == SELECT_TYPE_ADMIN) {
                    simpleActionBar.setTitle(getString("ChannelAddAdmin", R.string.ChannelAddAdmin));
                } else if (selectType == SELECT_TYPE_BLOCK) {
                    simpleActionBar.setTitle(getString("ChannelBlockUser", R.string.ChannelBlockUser));
                } else if (selectType == SELECT_TYPE_EXCEPTION) {
                    simpleActionBar.setTitle(getString("ChannelAddException", R.string.ChannelAddException));
                }
            }
        }
        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (checkDiscard(true)) {
                        finishFragment();
                    }
                } else if (id == done_button) {
                    processDone();
                } else if (id == retry_button && participantsLoadFailed) {
                    loadChatParticipants(0, 200);
                }
            }
        });
        if (selectType != SELECT_TYPE_MEMBERS || type == TYPE_USERS || type == TYPE_BANNED || type == TYPE_KICKED) {
            searchListViewAdapter = new SearchAdapter(context);
            SimpleActionBarMenu menu = simpleActionBar.createMenu();
            searchItem = menu.addItem(search_button, R.drawable.outline_header_search).setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
                @Override
                public void onSearchExpand() {
                    searching = true;
                    cancelParticipantsViewportCheck();
                    updateParticipantsLoadState();
                }

                @Override
                public void onSearchCollapse() {
                    searchListViewAdapter.searchUsers(null);
                    searching = false;
                    listView.setAnimateEmptyView(false, 0);
                    listView.setAdapter(listViewAdapter);
                    listViewAdapter.notifyDataSetChanged();
                    wakeListContentReveal(listView);
                    listView.setFastScrollVisible(true);
                    listView.setVerticalScrollBarEnabled(false);
                    updateParticipantsLoadState();
                    scheduleParticipantsViewportCheck();
                }

                @Override
                public void onTextChanged(EditText editText) {
                    if (searchListViewAdapter == null) {
                        return;
                    }
                    String text = editText.getText().toString();
                    int oldItemsCount = listView.getAdapter() == null ? 0 : listView.getAdapter().getItemCount();
                    searchListViewAdapter.searchUsers(text);
                    if (TextUtils.isEmpty(text) && listView != null && listView.getAdapter() != listViewAdapter) {
                        listView.setAnimateEmptyView(false, 0);
                        listView.setAdapter(listViewAdapter);
                        if (oldItemsCount == 0) {
                            showItemsAnimated(0);
                        }
                    }
                    if (progressBar != null) progressBar.setVisibility(View.GONE);
                    flickerLoadingView.setVisibility(View.VISIBLE);
                }
            });
            if (type == TYPE_BANNED && !firstLoaded) {
                searchItem.setVisibility(View.GONE);
            }
            if (type == TYPE_KICKED) {
                searchItem.setSearchFieldHint(getString("ChannelSearchException", R.string.ChannelSearchException));
            } else {
                searchItem.setSearchFieldHint(getString("Search", R.string.Search));
            }
            if (!(ChatObject.isChannel(currentChat) || currentChat.creator)) {
                searchItem.setVisibility(View.GONE);
            }

            if (type == TYPE_KICKED) {
                doneItem = simpleActionBar.createDoneButton(done_button, getString(R.string.Save));
            }
        } else if (type == TYPE_ADMIN && ChatObject.isChannelAndNotMegaGroup(currentChat) && ChatObject.hasAdminRights(currentChat)) {
            doneItem = simpleActionBar.createDoneButton(done_button, getString(R.string.Save));
        }
        if (ChatObject.isChannel(currentChat)) {
            retryItem = simpleActionBar.createMenu().addItem(retry_button, getString(R.string.Retry));
            retryItem.setVisibility(View.GONE);
        }

        fragmentView = new FrameLayout(context);
        FrameLayout frameLayout = (FrameLayout) fragmentView;

        FrameLayout progressLayout = new FrameLayout(context);
        flickerLoadingView = new FlickerLoadingView(context);
        flickerLoadingView.setViewType(FlickerLoadingView.USERS_TYPE);
        flickerLoadingView.showDate(false);
        flickerLoadingView.setUseHeaderOffset(false);
        flickerLoadingView.setColors(Theme.key_actionBarDefaultSubmenuBackground, Theme.key_listSelector, Theme.key_listSelector);
        progressLayout.addView(flickerLoadingView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT, Gravity.NO_GRAVITY, 12, 30, 12, 0));

        progressBar = null;
        if (!isParticipantCategory()) {
        progressBar = new RadialProgressView(context);
        progressLayout.addView(progressBar, LayoutHelper.createFrame(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER));

        }
        flickerLoadingView.setVisibility(View.GONE);
        if (progressBar != null) progressBar.setVisibility(View.GONE);

        emptyView = new StickerEmptyView(context, progressLayout, StickerEmptyView.STICKER_TYPE_SEARCH);
        emptyView.title.setText(getString(R.string.NoResult));
        emptyView.subtitle.setText(getString(R.string.SearchEmptyViewFilteredSubtitle2));
        emptyView.setVisibility(View.GONE);
        emptyView.setAnimateLayoutChange(true);
        emptyView.showProgress(!isParticipantCategory(), false);

        emptyView.addView(progressLayout, 0);

        listView = new RecyclerListView(context) {
            private int contentCaptureDepth;
            @Override
            protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                scheduleParticipantsViewportCheck();
                wakeListContentReveal(this);
            }

            @Override
            protected void dispatchDraw(Canvas canvas) {
                if (contentCaptureDepth == 0 && canvas.isHardwareAccelerated()) {
                    if ((!ListContentReveal.isMotionEnabled() || !canPresentParticipantList(this))
                            && getItemAnimator() != null && getItemAnimator().isRunning()) getItemAnimator().endAnimations();
                    advanceListContentReveal(this, canvas);
                }
                super.dispatchDraw(canvas);
            }

            @Override
            public void capture(Canvas canvas, RectF position) {
                contentCaptureDepth++;
                try {
                    super.capture(canvas, position);
                } finally {
                    contentCaptureDepth--;
                }
            }

            @Override
            protected void captureChildren(Canvas canvas, RectF position, long drawingTime) {
                contentCaptureDepth++;
                try {
                    super.captureChildren(canvas, position, drawingTime);
                } finally {
                    contentCaptureDepth--;
                }
            }
            @Override
            public boolean drawChild(Canvas canvas, View child, long drawingTime) {
                if (listView == this && child instanceof ParticipantLoadingCell) {
                    float alpha = ((ParticipantLoadingCell) child).reveal.getAlpha();
                    if (alpha < 1f) {
                        int save = canvas.saveLayerAlpha(child.getLeft(), child.getTop(), child.getRight(), child.getBottom(), Math.round(alpha * 255));
                        boolean drawn = super.drawChild(canvas, child, drawingTime);
                        canvas.restoreToCount(save);
                        return drawn;
                    }
                }
                boolean search = getAdapter() == searchListViewAdapter;
                int position = getChildAdapterPosition(child);
                if (listView == this && child instanceof ManageChatUserCell && position >= 0 && search && position >= searchFadeFrom) {
                    float alpha = searchReveal.getAlpha();
                    if (alpha < 1f) {
                        int save = canvas.saveLayerAlpha(child.getLeft(), child.getTop(), child.getRight(), child.getBottom(), Math.round(alpha * 255));
                        boolean drawn = super.drawChild(canvas, child, drawingTime);
                        canvas.restoreToCount(save);
                        return drawn;
                    }
                }
                return super.drawChild(canvas, child, drawingTime);
            }

            @Override
            protected void onAttachedToWindow() {
                super.onAttachedToWindow();
                if (listView == this && !participantsDestroyed) {
                    UiAnimationClock.setResumeCallback(contentRevealResume, true);
                    wakeListContentReveal(this);
                }
            }

            @Override
            protected void onDetachedFromWindow() {
                if (listView == this) {
                    suspendListContentReveal();
                    UiAnimationClock.setResumeCallback(contentRevealResume, false);
                }
                super.onDetachedFromWindow();
            }

            @Override
            public void onWindowFocusChanged(boolean hasWindowFocus) {
                super.onWindowFocusChanged(hasWindowFocus);
                if (listView != this) return;
                if (hasWindowFocus) wakeListContentReveal(this);
                else suspendListContentReveal();
            }

            @Override
            protected void onWindowVisibilityChanged(int visibility) {
                super.onWindowVisibilityChanged(visibility);
                if (listView != this) return;
                if (visibility == View.VISIBLE) wakeListContentReveal(this);
                else suspendListContentReveal();
            }

            @Override
            protected void onVisibilityChanged(View changedView, int visibility) {
                super.onVisibilityChanged(changedView, visibility);
                if (listView != this) return;
                if (visibility == View.VISIBLE) wakeListContentReveal(this);
                else suspendListContentReveal();
            }
            @Override
            public void invalidate() {
                super.invalidate();
                if (fragmentView != null) {
                    fragmentView.invalidate();
                }
            }
        };
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setLayoutManager(layoutManager = new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false) {
            @Override
            public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler, RecyclerView.State state) {
                if (!firstLoaded && type == TYPE_BANNED && participants.size() == 0) {
                    return 0;
                }
                return super.scrollVerticallyBy(dy, recycler, state);
            }
        });
        DefaultItemAnimator itemAnimator = new DefaultItemAnimator() {

            AnimationNotificationsLocker notificationsLocker = new AnimationNotificationsLocker();;

            @Override
            protected void onAllAnimationsDone() {
                super.onAllAnimationsDone();
                participantListAppearanceRunning = false;
                notificationsLocker.unlock();
                if (isParticipantCategory()) listView.invalidate();
            }

            @Override
            public void endAnimations() {
                super.endAnimations();
                notificationsLocker.unlock();
                pendingParticipantListAppearance = false;
                participantListAppearanceRunning = false;
                setDurations(420);
            }

            @Override
            public void runPendingAnimations() {
                setDurations(pendingParticipantListAppearance ? 180 : 420);
                participantListAppearanceRunning |= pendingParticipantListAppearance;
                pendingParticipantListAppearance = false;
                if (!ListContentReveal.isMotionEnabled() || !canPresentParticipantList(listView)) {
                    endAnimations();
                    return;
                }
                boolean removalsPending = !mPendingRemovals.isEmpty();
                boolean movesPending = !mPendingMoves.isEmpty();
                boolean changesPending = !mPendingChanges.isEmpty();
                boolean additionsPending = !mPendingAdditions.isEmpty();
                if (removalsPending || movesPending || additionsPending || changesPending) {
                    notificationsLocker.lock();
                }
                super.runPendingAnimations();
                if (!isRunning()) participantListAppearanceRunning = false;
            }

            @Override
            protected void onAddAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onAddAnimationUpdate(holder);
                if (isParticipantCategory()) listView.invalidate();
            }

            @Override
            protected void onRemoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onRemoveAnimationUpdate(holder);
                if (isParticipantCategory()) listView.invalidate();
            }

            @Override
            protected void onMoveAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onMoveAnimationUpdate(holder);
                listView.invalidate();
            }

            @Override
            protected void onChangeAnimationUpdate(RecyclerView.ViewHolder holder) {
                super.onChangeAnimationUpdate(holder);
                listView.invalidate();
            }
        };
        itemAnimator.setDurations(420);
//        itemAnimator.setMoveDelay(0);
//        itemAnimator.setAddDelay(0);
        itemAnimator.setInterpolator(CubicBezierInterpolator.EASE_OUT_QUINT);
        itemAnimator.setDelayAnimations(false);
        itemAnimator.setSupportsChangeAnimations(false);
        listView.setItemAnimator(itemAnimator);
        listView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
        listView.setAdapter(listViewAdapter = new ListAdapter(context));
        listView.setVerticalScrollbarPosition(LocaleController.isRTL ? RecyclerListView.SCROLLBAR_POSITION_LEFT : RecyclerListView.SCROLLBAR_POSITION_RIGHT);
        frameLayout.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        frameLayout.addView(emptyView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        listView.setOnItemClickListener((view, position, x, y) -> {
            if (isFinished || participantsDestroyed || position < 0 || listView.getChildAdapterPosition(view) != position) {
                return;
            }
            boolean listAdapter = listView.getAdapter() == listViewAdapter;
            if (listAdapter && position == signMessagesRow) {
                signatures = !signatures;
                ((TextCheckCell) view).setChecked(signatures);

                AndroidUtilities.updateVisibleRows(listView);
                DiffCallback diffCallback = saveState();
                updateRows();
                updateListAnimated(diffCallback);

                listViewAdapter.notifyItemChanged(signMessagesInfoRow);
            } else if (listAdapter && position == signMessagesProfilesRow) {
                profiles = !profiles;
                ((TextCheckCell) view).setChecked(profiles);

                AndroidUtilities.updateVisibleRows(listView);
                DiffCallback diffCallback = saveState();
                updateRows();
                updateListAnimated(diffCallback);

                listViewAdapter.notifyItemChanged(signMessagesInfoRow);
            } else if (listAdapter && position == payRow) {
                enablePrice = !enablePrice;
                ((TextCheckCell) view).setChecked(enablePrice);

                AndroidUtilities.updateVisibleRows(listView);
                DiffCallback diffCallback = saveState();
                updateRows();
                updateListAnimated(diffCallback);

                listViewAdapter.notifyItemChanged(payRow);
            } else if (listAdapter) {
                if (isExpandableSendMediaRow(position)) {
                    CheckBoxCell checkBoxCell = (CheckBoxCell) view;
                    if (position == sendMediaPhotosRow) {
                        defaultBannedRights.send_photos = !defaultBannedRights.send_photos;
                    } else if (position == sendMediaVideosRow) {
                        defaultBannedRights.send_videos = !defaultBannedRights.send_videos;
                    } else if (position == sendMediaStickerGifsRow) {
                        defaultBannedRights.send_stickers = defaultBannedRights.send_games = defaultBannedRights.send_gifs = defaultBannedRights.send_inline = !defaultBannedRights.send_stickers;
                    } else if (position == sendMediaMusicRow) {
                        defaultBannedRights.send_audios = !defaultBannedRights.send_audios;
                    } else if (position == sendMediaFilesRow) {
                        defaultBannedRights.send_docs = !defaultBannedRights.send_docs;
                    } else if (position == sendMediaVoiceMessagesRow) {
                        defaultBannedRights.send_voices = !defaultBannedRights.send_voices;
                    } else if (position == sendMediaVideoMessagesRow) {
                        defaultBannedRights.send_roundvideos = !defaultBannedRights.send_roundvideos;
                    } else if (position == sendMediaEmbededLinksRow) {
                        if (defaultBannedRights.send_plain) {
                            View senMessagesView = layoutManager.findViewByPosition(sendMessagesRow);
                            if (senMessagesView != null) {
                                AndroidUtilities.shakeViewSpring(senMessagesView);
                                BotWebViewVibrationEffect.APP_ERROR.vibrate();
                                return;
                            }
                        }
                        defaultBannedRights.embed_links = !defaultBannedRights.embed_links;
                    } else if (position == sendPollsRow) {
                        defaultBannedRights.send_polls = !defaultBannedRights.send_polls;
                    } else if (position == sendReactionsRow) {
                        defaultBannedRights.send_reactions = !defaultBannedRights.send_reactions;
                    }

                    checkBoxCell.setChecked(!checkBoxCell.isChecked(), true);
                    AndroidUtilities.updateVisibleRows(listView);
                    DiffCallback diffCallback = saveState();
                    updateRows();
                    updateListAnimated(diffCallback);
                } else if (position == dontRestrictBoostersRow) {
                    TextCheckCell2 checkBoxCell = (TextCheckCell2) view;
                    isEnabledNotRestrictBoosters = !checkBoxCell.isChecked();
                    checkBoxCell.setChecked(isEnabledNotRestrictBoosters);
                    AndroidUtilities.updateVisibleRows(listView);
                    DiffCallback diffCallback = saveState();
                    updateRows();
                    updateListAnimated(diffCallback);
                } else if (position == addNewRow) {
                    if (type == TYPE_BANNED || type == TYPE_KICKED) {
                        Bundle bundle = new Bundle();
                        bundle.putLong("chat_id", chatId);
                        bundle.putInt("type", ChatUsersActivity.TYPE_USERS);
                        bundle.putInt("selectType", type == TYPE_BANNED ? ChatUsersActivity.SELECT_TYPE_BLOCK : ChatUsersActivity.SELECT_TYPE_EXCEPTION);
                        ChatUsersActivity fragment = new ChatUsersActivity(bundle);
                        fragment.setInfo(info);
                        fragment.setBannedRights(defaultBannedRights);
                        fragment.setDelegate(new ChatUsersActivityDelegate() {

                            @Override
                            public void didAddParticipantToList(long uid, TLObject participant) {
                                if (!(participant instanceof TLRPC.ChannelParticipant) || uid == 0 || getParticipantPeerId(participant) != uid) {
                                    return;
                                }
                                DiffCallback diffCallback = saveState();
                                TLObject previousParticipant = participantsMap.get(uid);
                                int index = previousParticipant == null ? -1 : participants.indexOf(previousParticipant);
                                if (index >= 0) {
                                    participants.set(index, participant);
                                } else {
                                    participants.add(participant);
                                }
                                participantsMap.put(uid, participant);
                                sortUsers(participants);
                                updateListAnimated(diffCallback);
                            }
                            @Override
                            public void didRemoveParticipantFromList(long uid) {
                                removeParticipants(uid);
                            }

                            @Override
                            public void didKickParticipant(long uid) {
                                if (participantsMap.get(uid) == null) {
                                    DiffCallback diffCallback = saveState();
                                    TLRPC.TL_channelParticipantBanned chatParticipant = new TLRPC.TL_channelParticipantBanned();
                                    if (uid > 0) {
                                        chatParticipant.peer = new TLGen_Peer_peerUser();
                                        chatParticipant.peer.user_id = uid;
                                    } else {
                                        chatParticipant.peer = new TLGen_Peer_peerChannel();
                                        chatParticipant.peer.channel_id = -uid;
                                    }
                                    chatParticipant.date = getConnectionsManager().getCurrentTime();
                                    chatParticipant.kicked_by = getAccountInstance().getUserConfig().clientUserId;
                                    info.kicked_count++;
                                    participants.add(chatParticipant);
                                    participantsMap.put(uid, chatParticipant);
                                    sortUsers(participants);
                                    updateListAnimated(diffCallback);
                                }
                            }
                        });
                        presentFragment(fragment);
                    } else if (type == TYPE_ADMIN) {
                        Bundle bundle = new Bundle();
                        bundle.putLong("chat_id", chatId);
                        bundle.putInt("type", ChatUsersActivity.TYPE_USERS);
                        bundle.putInt("selectType", ChatUsersActivity.SELECT_TYPE_ADMIN);
                        ChatUsersActivity fragment = new ChatUsersActivity(bundle);
                        fragment.setDelegate(new ChatUsersActivityDelegate() {
                            @Override
                            public void didAddParticipantToList(long uid, TLObject participant) {
                                if (uid != 0 && getParticipantPeerId(participant) == uid && participantsMap.get(uid) == null) {
                                    DiffCallback diffCallback = saveState();
                                    participants.add(participant);
                                    participantsMap.put(uid, participant);
                                    sortAdmins(participants);
                                    updateListAnimated(diffCallback);
                                }
                            }

                            @Override
                            public void didRemoveParticipantFromList(long uid) {
                                removeParticipants(uid);
                            }
                            @Override
                            public void didChangeOwner(TLGen_User user) {
                                onOwnerChaged(user);
                            }

                            @Override
                            public void didSelectUser(long uid) {
                                final TLGen_User user = getMessagesController().getUser(uid);
                                if (user != null) {
                                    AndroidUtilities.runOnUIThread(() -> {
                                        if (BulletinFactory.canShowBulletin(ChatUsersActivity.this)) {
                                            BulletinFactory.createPromoteToAdminBulletin(ChatUsersActivity.this, user.first_name).show();
                                        }
                                    }, 200);
                                }


                                if (participantsMap.get(uid) == null) {
                                    DiffCallback diffCallback = saveState();
                                    TLObject chatParticipant;
                                    if (ChatObject.isChannel(currentChat)) {
                                        TLRPC.TL_channelParticipantAdmin channelParticipant = new TLRPC.TL_channelParticipantAdmin();
                                        channelParticipant.peer = new TLGen_Peer_peerUser();
                                        channelParticipant.peer.user_id = uid;
                                        channelParticipant.date = getConnectionsManager().getCurrentTime();
                                        channelParticipant.promoted_by = getUserConfig().getClientUserId();
                                        chatParticipant = channelParticipant;
                                    } else {
                                        TLRPC.TL_chatParticipantAdmin basicParticipant = new TLRPC.TL_chatParticipantAdmin();
                                        basicParticipant.user_id = uid;
                                        basicParticipant.date = getConnectionsManager().getCurrentTime();
                                        basicParticipant.inviter_id = getUserConfig().getClientUserId();
                                        chatParticipant = basicParticipant;
                                    }
                                    participants.add(chatParticipant);
                                    participantsMap.put(uid, chatParticipant);

                                    sortAdmins(participants);
                                    updateListAnimated(diffCallback);
                                }
                            }
                        });
                        fragment.setInfo(info);
                        presentFragment(fragment);
                    } else if (type == TYPE_USERS) {
                        Bundle args = new Bundle();
                        args.putBoolean("addToGroup", true);
                        args.putLong(isChannel ? "channelId" : "chatId", currentChat.id);
                        GroupCreateActivity fragment = new GroupCreateActivity(args);
                        fragment.setInfo(info);
                        fragment.setIgnoreUsers(contactsMap != null && contactsMap.size() != 0 ? contactsMap : participantsMap);
                        fragment.setDelegate2(new GroupCreateActivity.ContactsAddActivityDelegate() {
                            @Override
                            public void didSelectUsers(ArrayList<TLGen_User> users, int fwdCount) {
                                if (fragment.getParentActivity() == null) {
                                    return;
                                }
                                getMessagesController().addUsersToChat(currentChat, ChatUsersActivity.this, users, fwdCount,
                                        ChatUsersActivity.this::queueParticipantAddition, user -> {

                                }, null);
                            }

                            @Override
                            public void needAddBot(TLGen_User user) {
                                openRightsEdit(user.id, null, null, null, "", true, ChatRightsEditActivity.TYPE_ADMIN, false);
                            }
                        });
                        presentFragment(fragment);
                    }
                    return;
                } else if (position == recentActionsRow) {
                    presentFragment(new ChannelAdminLogActivity(currentChat));
                    return;
                } else if (position == antiSpamRow) {
                    final TextCell textCell = (TextCell) view;
                    if (info != null && !info.antispam && getParticipantsCount() < getMessagesController().config.telegramAntispamGroupSizeMin.get()) {
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.msg_antispam, AndroidUtilities.replaceTags(LocaleController.formatPluralString("ChannelAntiSpamForbidden", getMessagesController().config.telegramAntispamGroupSizeMin.get()))).show();
                    } else if (info != null && ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_DELETE_MESSAGES) && !antiSpamToggleLoading) {
                        antiSpamToggleLoading = true;
                        boolean wasAntispam = info.antispam;
                        TLMethod_channels_toggleAntiSpam req = new TLMethod_channels_toggleAntiSpam();
                        req.channel = getMessagesController().getInputChannel(chatId);
                        textCell.setChecked(req.enabled = (info.antispam = !info.antispam));
                        textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_DELETE_MESSAGES) && (info == null || info.antispam || getParticipantsCount() >= getMessagesController().config.telegramAntispamGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                        getConnectionsManager().sendRequest(req, (res, err) -> {
                            if (res != null) {
                                getMessagesController().processUpdates((TLGen_Updates) res, false);
                                getMessagesController().putChatFull(info);
                            }
                            if (err != null && !"CHAT_NOT_MODIFIED".equals(err.text)) {
                                AndroidUtilities.runOnUIThread(() -> {
                                    if (getParentActivity() == null) {
                                        return;
                                    }
                                    textCell.setChecked(info.antispam = wasAntispam);
                                    textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_DELETE_MESSAGES) && (info == null || !info.antispam || getParticipantsCount() >= getMessagesController().config.telegramAntispamGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                                    BulletinFactory.of(ChatUsersActivity.this).createSimpleBulletin(R.raw.error, getString("UnknownError", R.string.UnknownError)).show();
                                });
                            }
                            antiSpamToggleLoading = false;
                        });
                    }
                    return;
                } else if (position == hideMembersRow) {
                    final TextCell textCell = (TextCell) view;
                    if (getParticipantsCount() < getMessagesController().config.hiddenMembersGroupSizeMin.get()) {
                        BulletinFactory.of(this).createSimpleBulletin(R.raw.contacts_sync_off, AndroidUtilities.replaceTags(LocaleController.formatPluralString("ChannelHiddenMembersForbidden", getMessagesController().config.hiddenMembersGroupSizeMin.get()))).show();
                    } else if (info != null && ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_BLOCK_USERS) && !hideMembersToggleLoading) {
                        hideMembersToggleLoading = true;
                        final boolean wasParticipantsHidden = info.participants_hidden;
                        final TLMethod_channels_toggleParticipantsHidden req = new TLMethod_channels_toggleParticipantsHidden();
                        req.channel = getMessagesController().getInputChannel(chatId);
                        textCell.setChecked(req.enabled = (info.participants_hidden = !info.participants_hidden));
                        textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_BLOCK_USERS) && (info == null || info.participants_hidden || getParticipantsCount() >= getMessagesController().config.hiddenMembersGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                        getConnectionsManager().sendRequest(req, (res, err) -> {
                            if (res != null) {
                                getMessagesController().processUpdates((TLGen_Updates) res, false);
                                getMessagesController().putChatFull(info);
                            }
                            if (err != null && !"CHAT_NOT_MODIFIED".equals(err.text)) {
                                AndroidUtilities.runOnUIThread(() -> {
                                    if (getParentActivity() == null) {
                                        return;
                                    }
                                    textCell.setChecked(info.participants_hidden = wasParticipantsHidden);
                                    textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_BLOCK_USERS) && (info == null || !info.participants_hidden || getParticipantsCount() >= getMessagesController().config.hiddenMembersGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                                    BulletinFactory.of(ChatUsersActivity.this).createSimpleBulletin(R.raw.error, getString("UnknownError", R.string.UnknownError)).show();
                                });
                            }
                            hideMembersToggleLoading = false;
                        });
                    }
                    return;
                } else if (position == tagsRow) {
                    if (currentChat == null) return;

                    final TextCell textCell = (TextCell) view;
                    final boolean wasChecked = textCell.isChecked();
                    textCell.setChecked(!textCell.isChecked());

                    final TLMethod_messages_editChatDefaultBannedRights req = new TLMethod_messages_editChatDefaultBannedRights();
                    req.peer = MessagesController.getInputPeer(currentChat);
                    if (currentChat.default_banned_rights == null) {
                        currentChat.default_banned_rights = new TLRPC.TL_chatBannedRights();
                    }
                    req.banned_rights = currentChat.default_banned_rights;
                    req.banned_rights.edit_rank = !textCell.isChecked();
                    getConnectionsManager().sendRequestTyped(req, AndroidUtilities::runOnUIThread, (res, err) -> {
                        if (res != null) {
                            getMessagesController().processUpdates(res, false);
                        } else if (err != null) {
                            textCell.setChecked(wasChecked);
                            BulletinFactory.of(ChatUsersActivity.this).showForError(err);
                        }
                    });
                } else if (position == removedUsersRow) {
                    Bundle args = new Bundle();
                    args.putLong("chat_id", chatId);
                    args.putInt("type", ChatUsersActivity.TYPE_BANNED);
                    ChatUsersActivity fragment = new ChatUsersActivity(args);
                    fragment.setInfo(info);
                    presentFragment(fragment);
                    return;
                } else if (position == gigaConvertRow) {
                    showDialog(new GigagroupConvertAlert(getParentActivity(), ChatUsersActivity.this) {
                        @Override
                        protected void onCovert() {
                            getMessagesController().convertToGigaGroup(getParentActivity(), currentChat, ChatUsersActivity.this, (result) -> {
                                if (result && parentLayout != null) {
                                    BaseFragment editActivity = parentLayout.getFragmentStack().get(parentLayout.getFragmentStack().size() - 2);
                                    if (editActivity instanceof ChatEditActivity) {
                                        editActivity.removeSelfFromStack();

                                        Bundle args = new Bundle();
                                        args.putLong("chat_id", chatId);
                                        ChatEditActivity fragment = new ChatEditActivity(args);
                                        fragment.setInfo(info);
                                        parentLayout.addFragmentToStack(fragment, parentLayout.getFragmentStack().size() - 1);
                                        finishFragment();
                                        fragment.showConvertTooltip();
                                    } else {
                                        finishFragment();
                                    }
                                }
                            });
                        }

                        @Override
                        protected void onCancel() {

                        }
                    });
                } else if (position == addNew2Row) {
                    if (info != null) {
                        ManageLinksActivity fragment = new ManageLinksActivity(chatId, 0, 0);
                        fragment.setInfo(info, info.exported_invite);
                        presentFragment(fragment);
                    }
                    return;
                } else if (position > permissionsSectionRow && position <= Math.max(manageTopicsRow, changeInfoRow) || position == manageLinkedPeersRow) {
                    TextCheckCell2 checkCell = (TextCheckCell2) view;
                    if (!checkCell.isEnabled()) {
                        return;
                    }
                    if (checkCell.hasIcon()) {
                        if (ChatObject.isPublic(currentChat) && (position == pinMessagesRow || position == changeInfoRow)) {
                            BulletinFactory.of(this).createErrorBulletin(getString(R.string.EditCantEditPermissionsPublic)).show();
                        } else if (ChatObject.isDiscussionGroup(currentAccount, chatId) && (position == pinMessagesRow || position == changeInfoRow)) {
                            BulletinFactory.of(this).createErrorBulletin(getString(R.string.EditCantEditPermissionsDiscussion)).show();
                        } else {
                            BulletinFactory.of(this).createErrorBulletin(getString("EditCantEditPermissions", R.string.EditCantEditPermissions)).show();
                        }
                        return;
                    }
                    if (position == sendMediaRow) {
                        //defaultBannedRights.send_media = !defaultBannedRights.send_media;
                        DiffCallback diffCallback = saveState();
                        sendMediaExpanded = !sendMediaExpanded;
                        AndroidUtilities.updateVisibleRows(listView);
                        updateListAnimated(diffCallback);
                        return;
                    }
                    checkCell.setChecked(!checkCell.isChecked());
                    if (position == changeInfoRow) {
                        defaultBannedRights.change_info = !defaultBannedRights.change_info;
                    } else if (position == manageLinkedPeersRow) {
                        defaultBannedRights.manage_linked_peers = !defaultBannedRights.manage_linked_peers;
                    } else if (position == addUsersRow) {
                        defaultBannedRights.invite_users = !defaultBannedRights.invite_users;
                    } else if (position == manageTopicsRow) {
                        defaultBannedRights.manage_topics = !defaultBannedRights.manage_topics;
                    } else if (position == pinMessagesRow) {
                        defaultBannedRights.pin_messages = !defaultBannedRights.pin_messages;
                    } else if (position == editTagRow) {
                        defaultBannedRights.edit_rank = !defaultBannedRights.edit_rank;
                    } else {
                        if (position == sendMessagesRow) {
                            defaultBannedRights.send_plain = !defaultBannedRights.send_plain;
                            if (sendMediaEmbededLinksRow >= 0) {
                                listViewAdapter.notifyItemChanged(sendMediaEmbededLinksRow);
                            }
                            if (sendMediaRow >= 0) {
                                listViewAdapter.notifyItemChanged(sendMediaRow);
                            }
                            DiffCallback diffCallback = saveState();
                            updateRows();
                            updateListAnimated(diffCallback);
                        } else if (position == sendMediaRow) {
                            DiffCallback diffCallback = saveState();
                            sendMediaExpanded = !sendMediaExpanded;
                            AndroidUtilities.updateVisibleRows(listView);
                            updateListAnimated(diffCallback);
                        } else if (position == sendStickersRow) {
                            defaultBannedRights.send_stickers = defaultBannedRights.send_games = defaultBannedRights.send_gifs = defaultBannedRights.send_inline = !defaultBannedRights.send_stickers;
                        } else if (position == embedLinksRow) {
                            defaultBannedRights.embed_links = !defaultBannedRights.embed_links;
                        } else if (position == sendPollsRow) {
                            defaultBannedRights.send_polls = !defaultBannedRights.send_polls;
                        }
                    }
                    return;
                }
            }

            TLRPC.TL_chatBannedRights bannedRights = null;
            TLRPC.TL_chatAdminRights adminRights = null;
            String rank = "";
            final TLObject participant;
            long peerId = 0;
            long promoted_by = 0;
            boolean canEditAdmin = false;
            if (listAdapter) {
                participant = listViewAdapter.getItem(position);
                if (participant instanceof TLGen_User) {
                    peerId = ((TLGen_User) participant).id;
                    canEditAdmin = true;
                } else if (participant instanceof TLRPC.ChannelParticipant) {
                    TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
                    peerId = getParticipantPeerId(channelParticipant);
                    bannedRights = channelParticipant.banned_rights;
                    adminRights = channelParticipant.admin_rights;
                    rank = channelParticipant.rank;
                    canEditAdmin = !(channelParticipant instanceof TLRPC.TL_channelParticipantAdmin || channelParticipant instanceof TLRPC.TL_channelParticipantCreator) || channelParticipant.can_edit;
                    if (participant instanceof TLRPC.TL_channelParticipantCreator) {
                        adminRights = ((TLRPC.TL_channelParticipantCreator) participant).admin_rights;
                        if (adminRights == null) {
                            adminRights = new TLRPC.TL_chatAdminRights();
                            adminRights.change_info = adminRights.post_messages = adminRights.edit_messages =
                                    adminRights.delete_messages = adminRights.ban_users = adminRights.invite_users =
                                            adminRights.manage_topics = adminRights.pin_messages = adminRights.add_admins = adminRights.manage_ranks = true;
                            if (!isChannel) {
                                adminRights.manage_call = true;
                            }
                        }
                    }
                } else if (participant instanceof TLRPC.ChatParticipant) {
                    TLRPC.ChatParticipant chatParticipant = (TLRPC.ChatParticipant) participant;
                    peerId = chatParticipant.user_id;
                    canEditAdmin = currentChat.creator;
                    if (participant instanceof TLRPC.TL_chatParticipantCreator) {
                        adminRights = new TLRPC.TL_chatAdminRights();
                        adminRights.change_info = adminRights.post_messages = adminRights.edit_messages =
                                adminRights.delete_messages = adminRights.ban_users = adminRights.invite_users =
                                        adminRights.manage_topics = adminRights.pin_messages = adminRights.add_admins = adminRights.manage_ranks = true;
                        if (!isChannel) {
                            adminRights.manage_call = true;
                        }
                    }
                }
            } else {
                TLObject object = searchListViewAdapter.getItem(position);
                if (object instanceof TLGen_User) {
                    TLGen_User user = (TLGen_User) object;
                    getMessagesController().putUser(user, false);
                    participant = getAnyParticipant(peerId = user.id);
                } else if (object instanceof TLRPC.ChannelParticipant || object instanceof TLRPC.ChatParticipant) {
                    participant = object;
                } else {
                    participant = null;
                }
                if (participant instanceof TLRPC.ChannelParticipant) {
                    TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
                    peerId = getParticipantPeerId(channelParticipant);
                    canEditAdmin = !(channelParticipant instanceof TLRPC.TL_channelParticipantAdmin || channelParticipant instanceof TLRPC.TL_channelParticipantCreator) || channelParticipant.can_edit;
                    bannedRights = channelParticipant.banned_rights;
                    adminRights = channelParticipant.admin_rights;
                    rank = channelParticipant.rank;
                } else if (participant instanceof TLRPC.ChatParticipant) {
                    TLRPC.ChatParticipant chatParticipant = (TLRPC.ChatParticipant) participant;
                    peerId = chatParticipant.user_id;
                    canEditAdmin = currentChat.creator;
                    bannedRights = null;
                    adminRights = null;
                } else if (participant == null) {
                    canEditAdmin = true;
                }
            }
            if (peerId != 0) {
                if (selectType != SELECT_TYPE_MEMBERS) {
                    if (selectType == SELECT_TYPE_EXCEPTION || selectType == SELECT_TYPE_ADMIN) {
                        if (selectType != SELECT_TYPE_ADMIN && canEditAdmin && (participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_chatParticipantAdmin)) {
                            final TLGen_User user = getMessagesController().getUser(peerId);
                            final TLRPC.TL_chatBannedRights br = bannedRights;
                            final TLRPC.TL_chatAdminRights ar = adminRights;
                            final boolean canEdit = canEditAdmin;
                            final String rankFinal = rank;
                            AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
                            builder.setTitle(getString("AppName", R.string.AppName));
                            builder.setMessage(LocaleController.formatString("AdminWillBeRemoved", R.string.AdminWillBeRemoved, UserObject.getUserName(user)));
                            builder.setPositiveButton(getString("OK", R.string.OK), (dialog, which) -> openRightsEdit(user.id, participant, ar, br, rankFinal, canEdit, selectType == SELECT_TYPE_ADMIN ? 0 : 1, false));
                            builder.setNegativeButton(getString("Cancel", R.string.Cancel), null);
                            showDialog(builder.create());
                        } else {
                            openRightsEdit(peerId, participant, adminRights, bannedRights, rank, canEditAdmin, selectType == SELECT_TYPE_ADMIN ? 0 : 1, selectType == SELECT_TYPE_ADMIN || selectType == SELECT_TYPE_EXCEPTION);
                        }
                    } else {
                        removeParticipant(peerId);
                    }
                } else {
                    boolean canEdit = false;
                    if (type == TYPE_ADMIN) {
                        canEdit = peerId != getUserConfig().getClientUserId() && (currentChat.creator || canEditAdmin);
                    } else if (type == TYPE_BANNED || type == TYPE_KICKED) {
                        canEdit = ChatObject.canBlockUsers(currentChat);
                    }
                    if (type == TYPE_BANNED || type != TYPE_ADMIN && isChannel || type == TYPE_USERS && selectType == SELECT_TYPE_MEMBERS) {
                        if (peerId == getUserConfig().getClientUserId()) {
                            return;
                        }
                        Bundle args = new Bundle();
                        if (peerId > 0) {
                            args.putLong("user_id", peerId);
                        } else {
                            args.putLong("chat_id", -peerId);
                        }
                        presentFragment(new ProfileActivity(args));
                    } else {
                        if (bannedRights == null) {
                            bannedRights = new TLRPC.TL_chatBannedRights();
                            bannedRights.view_messages = true;
                            bannedRights.send_stickers = true;
                            bannedRights.send_media = true;
                            bannedRights.send_photos = true;
                            bannedRights.send_videos = true;
                            bannedRights.send_roundvideos = true;
                            bannedRights.send_audios = true;
                            bannedRights.send_voices = true;
                            bannedRights.send_docs = true;
                            bannedRights.embed_links = true;
                            bannedRights.send_plain = true;
                            bannedRights.send_messages = true;
                            bannedRights.send_games = true;
                            bannedRights.send_inline = true;
                            bannedRights.send_gifs = true;
                            bannedRights.pin_messages = true;
                            bannedRights.edit_rank = true;
                            bannedRights.send_reactions = true;
                            bannedRights.send_polls = true;
                            bannedRights.invite_users = true;
                            bannedRights.manage_topics = true;
                            bannedRights.change_info = true;
                        }
                        final long selectedPeerId = peerId;
                        ChatRightsEditActivity fragment = new ChatRightsEditActivity(peerId, chatId, adminRights, defaultBannedRights, bannedRights, rank, type == TYPE_ADMIN ? ChatRightsEditActivity.TYPE_ADMIN : ChatRightsEditActivity.TYPE_BANNED, canEdit, participant == null, null);
                        fragment.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
                            @Override
                            public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                                if ((type == TYPE_BANNED || type == TYPE_KICKED) && rights == 2) {
                                    removeParticipants(selectedPeerId);
                                    return;
                                }
                                if (participant instanceof TLRPC.ChannelParticipant) {
                                    TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
                                    channelParticipant.admin_rights = rightsAdmin;
                                    channelParticipant.banned_rights = rightsBanned;
                                    channelParticipant.rank = rank;
                                    updateParticipantWithRights(channelParticipant, rightsAdmin, rightsBanned, 0, false);
                                }
                            }

                            @Override
                            public void didChangeOwner(TLGen_User user) {
                                onOwnerChaged(user);
                            }
                        });
                        presentFragment(fragment);
                    }
                }
            }
        });

        listView.setOnItemLongClickListener((view, position) -> {
            if (getParentActivity() != null && listView.getAdapter() == listViewAdapter) {
                return createMenuForParticipant(listViewAdapter.getItem(position), false, view);
            }
            return false;
        });
        listView.setOnTouchEndListener(applyPendingParticipantsResponse);
        listView.setOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recyclerView.postOnAnimation(applyPendingParticipantsResponse);
                }
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING && getParentActivity() != null) {
                    AndroidUtilities.hideKeyboard(getParentActivity().getCurrentFocus());
                }
            }

            @Override
            public void onScrolled(RecyclerView recyclerView, int dx, int dy) {
                if (dy > 0) {
                    loadNextParticipantsPage(false);
                }
            }
        });

        undoView = new UndoView(context);
        frameLayout.addView(undoView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.BOTTOM | Gravity.LEFT, 8, 0, 8, 8));

        updateRows();

        listView.setEmptyView(emptyView);
        listView.setAnimateEmptyView(false, 0);

        if (needOpenSearch) {
            searchItem.openSearch(false);
        }
        updateParticipantsLoadState();

        return fragmentView;
    }

    private int getParticipantsCount() {
        if (info == null) {
            return 0;
        }
        int count = info.participants_count;
        if (info.participants != null && info.participants.participants != null) {
            count = Math.max(count, info.participants.participants.size());
        }
        return count;
    }

    private void setBannedRights(TLRPC.TL_chatBannedRights defaultBannedRights) {
        if (defaultBannedRights != null) {
            this.defaultBannedRights = defaultBannedRights;
        }
    }

    public static void sortAdmins(ArrayList<TLObject> participants) {
        Collections.sort(participants, (lhs, rhs) -> {
            long peer1 = getParticipantPeerId(lhs);
            long peer2 = getParticipantPeerId(rhs);
            if (peer1 == 0 || peer2 == 0) {
                return peer1 == peer2 ? 0 : peer1 == 0 ? 1 : -1;
            }
            int type1 = getChannelAdminParticipantType(lhs);
            int type2 = getChannelAdminParticipantType(rhs);
            if (type1 > type2) {
                return 1;
            } else if (type1 < type2) {
                return -1;
            }
            return Long.compare(peer1, peer2);
        });
    }

    private void showItemsAnimated(int from) {
        if (participantsDestroyed || isFinished || !searching || listView == null || listView.getAdapter() != searchListViewAdapter) {
            return;
        }
        searchFadeFrom = Math.max(0, from);
        searchReveal.start(ListContentReveal.isMotionEnabled());
        wakeListContentReveal(listView);
    }

    private static void settlePresentedContent(ListContentReveal reveal) {
        if (reveal.hasStarted()) reveal.finish();
        else reveal.suspend();
    }

    private void suspendListContentReveal() {
        searchReveal.suspend();
        if (listView != null) {
            for (int i = 0; i < listView.getChildCount(); i++) {
                View child = listView.getChildAt(i);
                if (child instanceof ParticipantLoadingCell) ((ParticipantLoadingCell) child).reveal.suspend();
            }
            if (listView.getItemAnimator() != null) listView.getItemAnimator().endAnimations();
        }
    }

    private final class ParticipantLoadingCell extends LoadingCell {
        final ListContentReveal reveal = new ListContentReveal();
        int phase = -1;

        ParticipantLoadingCell(Context context) {
            super(context, dp(40), dp(56));
        }

        void bind() {
            if (phase == participantLoadingPhase) return;
            phase = participantLoadingPhase;
            reveal.start(ListContentReveal.isMotionEnabled());
        }
    }

    private boolean hasPresentedParticipantLoading() {
        if (listView == null || listView.getAdapter() != listViewAdapter || !canPresentListContent(listView)
                || !ListContentReveal.isMotionEnabled()) return false;
        for (int i = 0; i < listView.getChildCount(); i++) {
            View child = listView.getChildAt(i);
            if (child instanceof ParticipantLoadingCell && ((ParticipantLoadingCell) child).phase == participantLoadingPhase
                    && ((ParticipantLoadingCell) child).reveal.hasStarted() && ((ParticipantLoadingCell) child).reveal.getAlpha() > 0f) return true;
        }
        return false;
    }

    private void advanceParticipantLoading(RecyclerListView owner, Canvas canvas) {
        for (int i = 0; i < owner.getChildCount(); i++) {
            View child = owner.getChildAt(i);
            if (!(child instanceof ParticipantLoadingCell)) continue;
            ParticipantLoadingCell cell = (ParticipantLoadingCell) child;
            int position = owner.getChildAdapterPosition(child);
            if (!cell.reveal.isPending()) continue;
            if (owner.getAdapter() != listViewAdapter || cell.phase != participantLoadingPhase
                    || position < 0 || position != loadingUserCellRow && position != loadingProgressRow
                    || !canPresentListContent(owner) || child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f
                    || !child.getGlobalVisibleRect(contentVisibleRect)
                    || canvas.quickReject(child.getX(), child.getY(), child.getX() + child.getWidth(), child.getY() + child.getHeight(), Canvas.EdgeType.AA)) {
                cell.reveal.suspend();
                continue;
            }
            if (!ListContentReveal.isMotionEnabled()) cell.reveal.finish();
            else cell.reveal.advance(SystemClock.uptimeMillis());
            if (cell.reveal.isPending()) owner.postInvalidateOnAnimation();
        }
    }

    private boolean canPresentListContent(RecyclerListView owner) {
        return canPresentListContent(owner, false);
    }

    private boolean canPresentParticipantList(RecyclerListView owner) {
        return canPresentListContent(owner, pendingParticipantListAppearance || participantListAppearanceRunning);
    }

    private boolean canPresentListContent(RecyclerListView owner, boolean allowOpening) {
        final boolean opening = allowOpening && participantListOpening && participantListOpeningProgress > 0f;
        if (owner == null || owner != listView || participantsDestroyed || isFinished || isPaused
                || !listPresentationVisible && !opening || inTransitionAnimation && !opening || UiAnimationClock.isPaused()
                || parentLayout != null && (parentLayout.getLastFragment() != this
                || parentLayout.isTransitionAnimationInProgress() && !opening || parentLayout.isSwipeInProgress())
                || !owner.isAttachedToWindow() || !owner.isShown() || !owner.hasWindowFocus()
                || owner.getWindowVisibility() != View.VISIBLE || owner.getWidth() <= 0 || owner.getHeight() <= 0
                || !owner.getGlobalVisibleRect(contentVisibleRect)) return false;
        for (View view = owner; view != null; view = view.getParent() instanceof View ? (View) view.getParent() : null) {
            if (view.getAlpha() <= 0f) return false;
        }
        return true;
    }

    private void advanceListContentReveal(RecyclerListView owner, Canvas canvas) {
        if (owner != listView || participantsDestroyed || isFinished) return;
        advanceParticipantLoading(owner, canvas);
        if (owner.getAdapter() != searchListViewAdapter) {
            searchReveal.suspend();
            return;
        }
        final ListContentReveal reveal = searchReveal;
        if (!reveal.isPending()) return;
        if (!canPresentListContent(owner)) {
            reveal.suspend();
            return;
        }
        for (int i = 0; i < owner.getChildCount(); i++) {
            final View child = owner.getChildAt(i);
            final int position = owner.getChildAdapterPosition(child);
            if (!(child instanceof ManageChatUserCell) || child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f
                    || position < 0 || child.getWidth() <= 0 || child.getHeight() <= 0
                    || position < searchFadeFrom
                    || !child.getGlobalVisibleRect(contentVisibleRect)
                    || canvas.quickReject(child.getX(), child.getY(), child.getX() + child.getWidth(), child.getY() + child.getHeight(), Canvas.EdgeType.AA)) continue;
            if (!ListContentReveal.isMotionEnabled()) reveal.finish();
            else reveal.advance(SystemClock.uptimeMillis());
            if (reveal.isPending()) owner.postInvalidateOnAnimation();
            return;
        }
        reveal.suspend();
    }

    private void wakeListContentReveal(RecyclerListView owner) {
        if (owner == null || owner != listView || participantsDestroyed || isFinished) return;
        for (int i = 0; i < owner.getChildCount(); i++) {
            View child = owner.getChildAt(i);
            if (child instanceof ParticipantLoadingCell && ((ParticipantLoadingCell) child).reveal.isPending()) {
                if (!ListContentReveal.isMotionEnabled()) ((ParticipantLoadingCell) child).reveal.finish();
                owner.invalidate();
            }
        }
        final boolean pending = owner.getAdapter() == searchListViewAdapter && searchReveal.isPending();
        if (!ListContentReveal.isMotionEnabled()) {
            searchReveal.finish();
        }
        if (pending) owner.invalidate();
    }

    public void setIgnoresUsers(LongSparseArray<TLGen_GroupCallParticipant> participants) {
        ignoredUsers = participants;
    }

    private void onOwnerChaged(TLGen_User user) {
        undoView.showWithAction(-chatId, isChannel ? UndoView.ACTION_OWNER_TRANSFERED_CHANNEL : UndoView.ACTION_OWNER_TRANSFERED_GROUP, user);
        boolean foundAny = false;
        currentChat.creator = false;
        for (int a = 0; a < 3; a++) {
            LongSparseArray<TLObject> map;
            ArrayList<TLObject> arrayList;
            boolean found = false;
            if (a == 0) {
                map = contactsMap;
                arrayList = contacts;
            } else if (a == 1) {
                map = botsMap;
                arrayList = bots;
            } else {
                map = participantsMap;
                arrayList = participants;
            }
            TLObject object = map.get(user.id);
            if (object instanceof TLRPC.ChannelParticipant) {
                TLRPC.TL_channelParticipantCreator creator = new TLRPC.TL_channelParticipantCreator();
                creator.peer = new TLGen_Peer_peerUser();
                creator.peer.user_id = user.id;
                map.put(user.id, creator);
                int index = arrayList.indexOf(object);
                if (index >= 0) {
                    arrayList.set(index, creator);
                }
                found = true;
                foundAny = true;
            }
            long selfUserId = getUserConfig().getClientUserId();
            object = map.get(selfUserId);
            if (object instanceof TLRPC.ChannelParticipant) {
                TLRPC.TL_channelParticipantAdmin admin = new TLRPC.TL_channelParticipantAdmin();
                admin.peer = new TLGen_Peer_peerUser();
                admin.peer.user_id = selfUserId;
                admin.self = true;
                admin.inviter_id = selfUserId;
                admin.promoted_by = selfUserId;
                admin.date = (int) (System.currentTimeMillis() / 1000);
                admin.admin_rights = new TLRPC.TL_chatAdminRights();
                admin.admin_rights.change_info = admin.admin_rights.post_messages = admin.admin_rights.edit_messages =
                        admin.admin_rights.delete_messages = admin.admin_rights.ban_users = admin.admin_rights.invite_users =
                                admin.admin_rights.manage_topics = admin.admin_rights.pin_messages = admin.admin_rights.manage_ranks = admin.admin_rights.add_admins = true;
                if (!isChannel) {
                    admin.admin_rights.manage_call = true;
                }
                map.put(selfUserId, admin);

                int index = arrayList.indexOf(object);
                if (index >= 0) {
                    arrayList.set(index, admin);
                }
                found = true;
            }
            if (found) {
                Collections.sort(arrayList, (lhs, rhs) -> {
                    int type1 = getChannelAdminParticipantType(lhs);
                    int type2 = getChannelAdminParticipantType(rhs);
                    if (type1 > type2) {
                        return 1;
                    } else if (type1 < type2) {
                        return -1;
                    }
                    return 0;
                });
            }
        }
        if (!foundAny) {
            TLRPC.TL_channelParticipantCreator creator = new TLRPC.TL_channelParticipantCreator();
            creator.peer = new TLGen_Peer_peerUser();
            creator.peer.user_id = user.id;
            participantsMap.put(user.id, creator);
            participants.add(creator);
            sortAdmins(participants);
            updateRows();
        }
        listViewAdapter.notifyDataSetChanged();
        if (delegate != null) {
            delegate.didChangeOwner(user);
        }
    }

    private void openRightsEdit2(long peerId, int date, TLObject participant, TLRPC.TL_chatAdminRights adminRights, TLRPC.TL_chatBannedRights bannedRights, String rank, boolean canEditAdmin, int type, boolean removeFragment) {
        boolean[] needShowBulletin = new boolean[1];
        final boolean isAdmin = participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_chatParticipantAdmin;
        ChatRightsEditActivity fragment = new ChatRightsEditActivity(peerId, chatId, adminRights, defaultBannedRights, bannedRights, rank, type, true, false, null) {
            @Override
            public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
                if (!isOpen && backward && needShowBulletin[0] && BulletinFactory.canShowBulletin(ChatUsersActivity.this)) {
                    if (peerId > 0) {
                        TLGen_User user = getMessagesController().getUser(peerId);
                        if (user != null) {
                            BulletinFactory.createPromoteToAdminBulletin(ChatUsersActivity.this, user.first_name).show();
                        }
                    } else {
                        TLGen_Chat chat = getMessagesController().getChat(-peerId);
                        if (chat != null) {
                            BulletinFactory.createPromoteToAdminBulletin(ChatUsersActivity.this, chat.title).show();
                        }
                    }
                }
            }
        };
        fragment.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
            @Override
            public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                if (type == 0) {
                    for (int a = 0; a < participants.size(); a++) {
                        TLObject p = participants.get(a);
                        if (p instanceof TLRPC.ChannelParticipant) {
                            TLRPC.ChannelParticipant p2 = (TLRPC.ChannelParticipant) p;
                            if (getParticipantPeerId(p2) == peerId) {
                                TLRPC.ChannelParticipant newPart;
                                if (rights == 1) {
                                    newPart = new TLRPC.TL_channelParticipantAdmin();
                                } else {
                                    newPart = new TLRPC.TL_channelParticipant();
                                }
                                newPart.admin_rights = rightsAdmin;
                                newPart.banned_rights = rightsBanned;
                                newPart.inviter_id = getUserConfig().getClientUserId();
                                if (peerId > 0) {
                                    newPart.peer = new TLGen_Peer_peerUser();
                                    newPart.peer.user_id = peerId;
                                } else {
                                    newPart.peer = new TLGen_Peer_peerChannel();
                                    newPart.peer.channel_id = -peerId;
                                }
                                newPart.date = date;
                                newPart.flags |= 4;
                                newPart.rank = rank;
                                participants.set(a, newPart);
                                break;
                            }
                        } else if (p instanceof TLRPC.ChatParticipant) {
                            TLRPC.ChatParticipant chatParticipant = (TLRPC.ChatParticipant) p;
                            TLRPC.ChatParticipant newParticipant;
                            if (rights == 1) {
                                newParticipant = new TLRPC.TL_chatParticipantAdmin();
                            } else {
                                newParticipant = new TLRPC.TL_chatParticipant();
                            }
                            newParticipant.user_id = chatParticipant.user_id;
                            newParticipant.date = chatParticipant.date;
                            newParticipant.inviter_id = chatParticipant.inviter_id;
                            int index = info.participants.participants.indexOf(chatParticipant);
                            if (index >= 0) {
                                info.participants.participants.set(index, newParticipant);
                            }
                            loadChatParticipants(0, 200);
                        }
                    }
                    if (rights == 1 && !isAdmin) {
                        needShowBulletin[0] = true;
                    }
                } else if (type == 1) {
                    if (rights == 0) {
                        removeParticipants(peerId);
                    }
                }
            }

            @Override
            public void didChangeOwner(TLGen_User user) {
                onOwnerChaged(user);
            }
        });
        presentFragment(fragment);
    }

    @Override
    public boolean canBeginSlide() {
        return checkDiscard(true);
    }

    private void openRightsEdit(long user_id, TLObject participant, TLRPC.TL_chatAdminRights adminRights, TLRPC.TL_chatBannedRights bannedRights, String rank, boolean canEditAdmin, int type, boolean removeFragment) {
        ChatRightsEditActivity fragment = new ChatRightsEditActivity(user_id, chatId, adminRights, defaultBannedRights, bannedRights, rank, type, canEditAdmin, participant == null, null);
        fragment.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
            @Override
            public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                if (type == ChatRightsEditActivity.TYPE_BANNED && rights == 2 ||
                        type == ChatRightsEditActivity.TYPE_ADMIN && rights == 0) {
                    if (delegate != null) {
                        delegate.didRemoveParticipantFromList(user_id);
                    }
                    if (removeFragment) {
                        removeSelfFromStack();
                    }
                    return;
                }
                TLObject updatedParticipant = participant;
                if (type == ChatRightsEditActivity.TYPE_BANNED &&
                        (!(participant instanceof TLRPC.TL_channelParticipantBanned) || getParticipantPeerId(participant) != user_id)) {
                    TLRPC.TL_channelParticipantBanned bannedParticipant = new TLRPC.TL_channelParticipantBanned();
                    if (user_id > 0) {
                        bannedParticipant.peer = new TLGen_Peer_peerUser();
                        bannedParticipant.peer.user_id = user_id;
                    } else {
                        bannedParticipant.peer = new TLGen_Peer_peerChannel();
                        bannedParticipant.peer.channel_id = -user_id;
                    }
                    bannedParticipant.date = getConnectionsManager().getCurrentTime();
                    bannedParticipant.kicked_by = getUserConfig().getClientUserId();
                    bannedParticipant.left = (rightsBanned != null && rightsBanned.view_messages) ||
                            (participant instanceof TLRPC.ChannelParticipant && getParticipantPeerId(participant) == user_id && ((TLRPC.ChannelParticipant) participant).left);
                    updatedParticipant = bannedParticipant;
                }
                if (updatedParticipant instanceof TLRPC.ChannelParticipant) {
                    TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) updatedParticipant;
                    channelParticipant.admin_rights = rightsAdmin;
                    channelParticipant.banned_rights = rightsBanned;
                    channelParticipant.rank = rank;
                }
                if (delegate != null && type == ChatRightsEditActivity.TYPE_ADMIN && rights == 1) {
                    delegate.didSelectUser(user_id);
                } else if (delegate != null && user_id != 0 && getParticipantPeerId(updatedParticipant) == user_id) {
                    delegate.didAddParticipantToList(user_id, updatedParticipant);
                }
                if (removeFragment) {
                    removeSelfFromStack();
                }
            }

            @Override
            public void didChangeOwner(TLGen_User user) {
                onOwnerChaged(user);
            }
        });
        presentFragment(fragment, removeFragment);
    }

    private void removeParticipant(long userId) {
        if (!ChatObject.isChannel(currentChat)) {
            return;
        }
        TLGen_User user = getMessagesController().getUser(userId);
        getMessagesController().deleteParticipantFromChat(chatId, user);
        if (delegate != null) {
            delegate.didKickParticipant(userId);
        }
        finishFragment();
    }

    private TLObject getAnyParticipant(long userId) {
        for (int a = 0; a < 3; a++) {
            LongSparseArray<TLObject> map;
            if (a == 0) {
                map = contactsMap;
            } else if (a == 1) {
                map = botsMap;
            } else {
                map = participantsMap;
            }
            TLObject p = map.get(userId);
            if (p != null) {
                return p;
            }
        }
        return null;
    }

    private void removeParticipants(TLObject object) {
        if (object instanceof TLRPC.ChatParticipant) {
            TLRPC.ChatParticipant chatParticipant = (TLRPC.ChatParticipant) object;
            removeParticipants(chatParticipant.user_id);
        } else if (object instanceof TLRPC.ChannelParticipant) {
            TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) object;
            removeParticipants(getParticipantPeerId(channelParticipant));
        }
    }

    private void removeParticipants(long peerId) {
        if (isFinished || peerId == 0) {
            return;
        }
        boolean updated = false;
        DiffCallback savedState = saveState();
        for (int a = 0; a < 3; a++) {
            LongSparseArray<TLObject> map;
            ArrayList<TLObject> arrayList;
            if (a == 0) {
                map = contactsMap;
                arrayList = contacts;
            } else if (a == 1) {
                map = botsMap;
                arrayList = bots;
            } else {
                map = participantsMap;
                arrayList = participants;
            }
            TLObject p = map.get(peerId);
            if (p != null) {
                map.remove(peerId);
                arrayList.remove(p);
                updated = true;
                if (type == TYPE_BANNED && info != null) {
                    info.kicked_count = Math.max(0, info.kicked_count - 1);
                }
            }
        }
        if (updated) {
            updateListAnimated(savedState);
        }
        if (listView != null && searchListViewAdapter != null && listView.getAdapter() == searchListViewAdapter) {
            searchListViewAdapter.removeUserId(peerId);
        }
    }

    private void updateParticipantWithRights(TLRPC.ChannelParticipant channelParticipant, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, long user_id, boolean withDelegate) {
        boolean delegateCalled = false;
        for (int a = 0; a < 3; a++) {
            LongSparseArray<TLObject> map;
            if (a == 0) {
                map = contactsMap;
            } else if (a == 1) {
                map = botsMap;
            } else {
                map = participantsMap;
            }
            TLObject p = map.get(getParticipantPeerId(channelParticipant));
            if (p instanceof TLRPC.ChannelParticipant) {
                channelParticipant = (TLRPC.ChannelParticipant) p;
                channelParticipant.admin_rights = rightsAdmin;
                channelParticipant.banned_rights = rightsBanned;
                if (withDelegate) {
                    channelParticipant.promoted_by = getUserConfig().getClientUserId();
                }
            }
            if (withDelegate && p != null && !delegateCalled && delegate != null) {
                delegateCalled = true;
                delegate.didAddParticipantToList(user_id, p);
            }
        }
    }

    private boolean createMenuForParticipant(final TLObject participant, boolean resultOnly, View view) {
        if (participant == null || selectType != SELECT_TYPE_MEMBERS) {
            return false;
        }
        long peerId;
        boolean canEdit;
        int date;
        TLRPC.TL_chatBannedRights bannedRights;
        TLRPC.TL_chatAdminRights adminRights;
        String rank;
        if (participant instanceof TLRPC.ChannelParticipant) {
            TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
            peerId = getParticipantPeerId(channelParticipant);
            canEdit = channelParticipant.can_edit;
            bannedRights = channelParticipant.banned_rights;
            adminRights = channelParticipant.admin_rights;
            date = channelParticipant.date;
            rank = channelParticipant.rank;
        } else if (participant instanceof TLRPC.ChatParticipant) {
            TLRPC.ChatParticipant chatParticipant = (TLRPC.ChatParticipant) participant;
            peerId = chatParticipant.user_id;
            date = chatParticipant.date;
            canEdit = ChatObject.canAddAdmins(currentChat);
            bannedRights = null;
            adminRights = null;
            rank = "";
        } else {
            peerId = 0;
            canEdit = false;
            bannedRights = null;
            adminRights = null;
            date = 0;
            rank = null;
        }
        if (peerId == 0 || peerId == getUserConfig().getClientUserId()) {
            return false;
        }
        if (type == TYPE_USERS) {
            final TLGen_User user = getMessagesController().getUser(peerId);
            boolean allowSetAdmin = ChatObject.canAddAdmins(currentChat) && (participant instanceof TLRPC.TL_channelParticipant || participant instanceof TLRPC.TL_channelParticipantBanned || participant instanceof TLRPC.TL_chatParticipant || canEdit);
            boolean canEditAdmin = !(participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_channelParticipantCreator || participant instanceof TLRPC.TL_chatParticipantCreator || participant instanceof TLRPC.TL_chatParticipantAdmin) || canEdit;
            boolean editingAdmin = participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_chatParticipantAdmin;
            boolean canChangePermission = ChatObject.canBlockUsers(currentChat) && canEditAdmin && !isChannel && ChatObject.isChannel(currentChat) && !currentChat.gigagroup;

            if (selectType == SELECT_TYPE_MEMBERS) {
                allowSetAdmin &= !UserObject.isDeleted(user);
            }

            boolean result = allowSetAdmin || (ChatObject.canBlockUsers(currentChat) && canEditAdmin);
            if (resultOnly || !result) {
                return result;
            }

            Utilities.Callback<Integer> openRightsFor = action ->
                openRightsEdit2(peerId, date, participant, adminRights, bannedRights, rank, canEditAdmin, action, false);

            ItemOptions.makeOptions(this, view)
                .setScrimViewBackground(listView.getClipBackground(view))
                .addIf(allowSetAdmin, R.drawable.msg_admins, editingAdmin ? getString(R.string.EditAdminRights) : getString(R.string.SetAsAdmin), () -> openRightsFor.run(0))
                .addIf(canChangePermission, R.drawable.msg_permissions, getString("ChangePermissions", R.string.ChangePermissions), () -> {
                    if (participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_chatParticipantAdmin) {
                        showDialog(
                            new AlertDialog.Builder(getParentActivity())
                                .setTitle(getString("AppName", R.string.AppName))
                                .setMessage(LocaleController.formatString(R.string.AdminWillBeRemoved, UserObject.getUserName(user)))
                                .setPositiveButton(getString("OK", R.string.OK), (dialog, which) -> openRightsFor.run(1))
                                .setNegativeButton(getString("Cancel", R.string.Cancel), null)
                                .create()
                        );
                    } else {
                        openRightsFor.run(1);
                    }
                })
                .addIf(ChatObject.canBlockUsers(currentChat) && canEditAdmin, R.drawable.msg_remove, isChannel ? getString("ChannelRemoveUser", R.string.ChannelRemoveUser) : getString("KickFromGroup", R.string.KickFromGroup), true, () -> {
                    getMessagesController().deleteParticipantFromChat(chatId, user);
                    removeParticipants(peerId);
                    if (currentChat != null && user != null && BulletinFactory.canShowBulletin(this)) {
                        BulletinFactory.createRemoveFromChatBulletin(this, user, currentChat.title).show();
                    }
                })
                .setMinWidth(190)
                .show();
        } else {

            ItemOptions options = ItemOptions.makeOptions(this, view);

            if (type == TYPE_KICKED && ChatObject.canBlockUsers(currentChat)) {
                options.add(R.drawable.msg_permissions, getString(R.string.ChannelEditPermissions), () -> {
                    ChatRightsEditActivity fragment = new ChatRightsEditActivity(peerId, chatId, null, defaultBannedRights, bannedRights, rank, ChatRightsEditActivity.TYPE_BANNED, true, false, null);
                    fragment.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
                        @Override
                        public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                            if (rights == 2) {
                                removeParticipants(peerId);
                                return;
                            }
                            if (participant instanceof TLRPC.ChannelParticipant) {
                                TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
                                channelParticipant.admin_rights = rightsAdmin;
                                channelParticipant.banned_rights = rightsBanned;
                                channelParticipant.rank = rank;
                                updateParticipantWithRights(channelParticipant, rightsAdmin, rightsBanned, 0, false);
                            }
                        }

                        @Override
                        public void didChangeOwner(TLGen_User user) {
                            onOwnerChaged(user);
                        }
                    });
                    presentFragment(fragment);
                });
                options.add(R.drawable.msg_delete, getString("ChannelDeleteFromList", R.string.ChannelDeleteFromList), true, () -> deletePeer(peerId));
            } else if (type == TYPE_BANNED && ChatObject.canBlockUsers(currentChat)) {
                if (ChatObject.canAddUsers(currentChat) && peerId > 0 && !ChatObject.isCommunity(currentChat)) {
                    options.add(R.drawable.msg_contact_add, isChannel ? getString(R.string.ChannelAddToChannel) : getString(R.string.ChannelAddToGroup), () -> {
                        deletePeer(peerId);
                        TLGen_User user = getMessagesController().getUser(peerId);
                        getMessagesController().addUserToChat(chatId, user, 0, null, ChatUsersActivity.this, null);
                    });
                }
                options.add(R.drawable.msg_delete, getString("ChannelDeleteFromList", R.string.ChannelDeleteFromList), true, () -> deletePeer(peerId));
            } else if (type == TYPE_ADMIN && ChatObject.canAddAdmins(currentChat) && canEdit) {
                if (currentChat.creator || !(participant instanceof TLRPC.TL_channelParticipantCreator)) {
                    options.add(R.drawable.msg_admins, getString("EditAdminRights", R.string.EditAdminRights), () -> {
                        ChatRightsEditActivity fragment = new ChatRightsEditActivity(peerId, chatId, adminRights, null, null, rank, ChatRightsEditActivity.TYPE_ADMIN, true, false, null);
                        fragment.setDelegate(new ChatRightsEditActivity.ChatRightsEditActivityDelegate() {
                            @Override
                            public void didSetRights(int rights, TLRPC.TL_chatAdminRights rightsAdmin, TLRPC.TL_chatBannedRights rightsBanned, String rank) {
                                if (rights == 0) {
                                    removeParticipants(peerId);
                                    return;
                                }
                                if (participant instanceof TLRPC.ChannelParticipant) {
                                    TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
                                    channelParticipant.admin_rights = rightsAdmin;
                                    channelParticipant.banned_rights = rightsBanned;
                                    channelParticipant.rank = rank;
                                    updateParticipantWithRights(channelParticipant, rightsAdmin, rightsBanned, 0, false);
                                }
                            }

                            @Override
                            public void didChangeOwner(TLGen_User user) {
                                onOwnerChaged(user);
                            }
                        });
                        presentFragment(fragment);
                    });
                }
                options.add(R.drawable.msg_remove, getString("ChannelRemoveUserAdmin", R.string.ChannelRemoveUserAdmin), true, () -> {
                    getMessagesController().setUserAdminRole(chatId, getMessagesController().getUser(peerId), new TLRPC.TL_chatAdminRights(), "", !isChannel, ChatUsersActivity.this, false, false, null, null);
                    removeParticipants(peerId);
                });
            }

            options.setScrimViewBackground(listView.getClipBackground(view));
            options.setMinWidth(190);

            boolean result = options.getItemsCount() > 0;
            if (resultOnly || !result) {
                return result;
            }

            options.show();
        }
        return true;
    }

    private void deletePeer(long peerId) {
        if (isCommunity) {
            TLMethod_communities_toggleParticipantBanned req =
                new TLMethod_communities_toggleParticipantBanned();
            req.participant = getMessagesController().getInputPeer(peerId);
            req.community = getMessagesController().getInputChannel(chatId);
            req.unban = true;
            getConnectionsManager().sendRequestTyped(req, AndroidUtilities::runOnUIThread, (response, error) -> {
                AndroidUtilities.runOnUIThread(() -> {
                    getMessagesController().loadFullChat(chatId, 0, true);
                }, 1000);
            });
        } else {
            TLMethod_channels_editBanned req = new TLMethod_channels_editBanned();
            req.participant = getMessagesController().getInputPeer(peerId);
            req.channel = getMessagesController().getInputChannel(chatId);
            req.banned_rights = new TLRPC.TL_chatBannedRights();
            getConnectionsManager().sendRequest(req, (response, error) -> {
                if (response != null) {
                    final TLGen_Updates updates = (TLGen_Updates) response;
                    getMessagesController().processUpdates(updates, false);
                    if (!updates.chats.isEmpty()) {
                        AndroidUtilities.runOnUIThread(() -> {
                            TLGen_Chat chat = updates.chats.get(0);
                            getMessagesController().loadFullChat(chat.id, 0, true);
                        }, 1000);
                    }
                }
            });
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.chatInfoDidLoad) {
            TLGen_ChatFull chatFull = (TLGen_ChatFull) args[0];
            boolean byChannelUsers = (Boolean) args[2];
            if (chatFull.id == chatId && (!byChannelUsers || !ChatObject.isChannel(currentChat))) {
                boolean hadInfo = info != null;
                info = chatFull;
                if (!hadInfo) {
                    selectedSlowmode = initialSlowmode = getCurrentSlowmode();
                    isEnabledNotRestrictBoosters = info.boosts_unrestrict > 0;
                    notRestrictBoosters = info.boosts_unrestrict;

                    final TLGen_Chat chat = getMessagesController().getChat(chatId);
                    final long stars = chat == null ? 0 : chat.send_paid_messages_stars;
                    initialEnablePrice = enablePrice = stars > 0;
                    initialStarsPrice = starsPrice = Utilities.clamp(stars > 0 ? stars : 10, getMessagesController().config.starsPaidMessageAmountMax.get(), 1);
                }
                AndroidUtilities.runOnUIThread(() -> loadChatParticipants(0, 200));
            }
        } else if (id == NotificationCenter.dialogDeleted) {
            long dialogId = (long) args[0];
            if (dialogId == -chatId) {
                if (parentLayout != null && parentLayout.getLastFragment() == this) {
                    finishFragment();
                } else {
                    removeSelfFromStack();
                }
            }
        }
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        return checkDiscard(invoked);
    }

    public void setDelegate(ChatUsersActivityDelegate chatUsersActivityDelegate) {
        delegate = chatUsersActivityDelegate;
    }

    private int getCurrentSlowmode() {
        if (info != null) {
            if (info.slowmode_seconds == 5) {
                return 1;
            } else if (info.slowmode_seconds == 10) {
                return 2;
            } else if (info.slowmode_seconds == 30) {
                return 3;
            } else if (info.slowmode_seconds == 60) {
                return 4;
            } else if (info.slowmode_seconds == 5 * 60) {
                return 5;
            } else if (info.slowmode_seconds == 15 * 60) {
                return 6;
            } else if (info.slowmode_seconds == 60 * 60) {
                return 7;
            }
        }
        return 0;
    }

    private int getSecondsForIndex(int index) {
        if (index == 1) {
            return 5;
        } else if (index == 2) {
            return 10;
        } else if (index == 3) {
            return 30;
        } else if (index == 4) {
            return 60;
        } else if (index == 5) {
            return 5 * 60;
        } else if (index == 6) {
            return 15 * 60;
        } else if (index == 7) {
            return 60 * 60;
        }
        return 0;
    }

    private String formatSeconds(int seconds) {
        if (seconds < 60) {
            return LocaleController.formatPluralString("Seconds", seconds);
        } else if (seconds < 60 * 60) {
            return LocaleController.formatPluralString("Minutes", seconds / 60);
        } else {
            return LocaleController.formatPluralString("Hours", seconds / 60 / 60);
        }
    }

    private boolean checkDiscard(boolean invoked) {
        if (transfer) return true;
        String newBannedRights = ChatObject.getBannedRightsString(defaultBannedRights);
        if (!newBannedRights.equals(initialBannedRights) || initialSlowmode != selectedSlowmode || hasNotRestrictBoostersChanges() || signatures != initialSignatures || (signatures && profiles) != initialProfiles) {
            if (invoked) {
                final AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity());
                builder.setTitle(getString("UserRestrictionsApplyChanges", R.string.UserRestrictionsApplyChanges));
                if (isChannel) {
                    builder.setMessage(getString("ChannelSettingsChangedAlert", R.string.ChannelSettingsChangedAlert));
                } else {
                    builder.setMessage(getString("GroupSettingsChangedAlert", R.string.GroupSettingsChangedAlert));
                }
                builder.setPositiveButton(getString("ApplyTheme", R.string.ApplyTheme), (dialogInterface, i) -> processDone());
                builder.setNegativeButton(getString("PassportDiscard", R.string.PassportDiscard), (dialog, which) -> finishFragment());
                showDialog(builder.create());
            }
            return false;
        }
        return true;
    }

    public boolean hasSelectType() {
        return selectType != SELECT_TYPE_MEMBERS;
    }

    private String formatUserPermissions(TLRPC.TL_chatBannedRights rights) {
        if (rights == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        if (rights.view_messages && defaultBannedRights.view_messages != rights.view_messages) {
            builder.append(getString("UserRestrictionsNoRead", R.string.UserRestrictionsNoRead));
        }
        if (rights.send_messages && defaultBannedRights.send_plain != rights.send_plain) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoSendText", R.string.UserRestrictionsNoSendText));
        }
        if (rights.send_media && defaultBannedRights.send_media != rights.send_media) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoSendMedia", R.string.UserRestrictionsNoSendMedia));
        } else {
            if (rights.send_photos && defaultBannedRights.send_photos != rights.send_photos) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendPhotos", R.string.UserRestrictionsNoSendPhotos));
            }
            if (rights.send_videos && defaultBannedRights.send_videos != rights.send_videos) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendVideos", R.string.UserRestrictionsNoSendVideos));
            }
            if (rights.send_audios && defaultBannedRights.send_audios != rights.send_audios) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendMusic", R.string.UserRestrictionsNoSendMusic));
            }
            if (rights.send_docs && defaultBannedRights.send_docs != rights.send_docs) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendDocs", R.string.UserRestrictionsNoSendDocs));
            }
            if (rights.send_voices && defaultBannedRights.send_voices != rights.send_voices) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendVoice", R.string.UserRestrictionsNoSendVoice));
            }
            if (rights.send_roundvideos && defaultBannedRights.send_roundvideos != rights.send_roundvideos) {
                if (builder.length() != 0) {
                    builder.append(", ");
                }
                builder.append(getString("UserRestrictionsNoSendRound", R.string.UserRestrictionsNoSendRound));
            }
        }
        if (rights.send_stickers && defaultBannedRights.send_stickers != rights.send_stickers) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoSendStickers", R.string.UserRestrictionsNoSendStickers));
        }
        if (rights.send_polls && defaultBannedRights.send_polls != rights.send_polls) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoSendPolls", R.string.UserRestrictionsNoSendPolls));
        }
        if (rights.embed_links && !rights.send_plain && defaultBannedRights.embed_links != rights.embed_links) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoEmbedLinks", R.string.UserRestrictionsNoEmbedLinks));
        }
        if (rights.invite_users && defaultBannedRights.invite_users != rights.invite_users) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString("UserRestrictionsNoInviteUsers", R.string.UserRestrictionsNoInviteUsers));
        }
        if (rights.pin_messages && defaultBannedRights.pin_messages != rights.pin_messages) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString(R.string.UserRestrictionsNoPinMessages));
        }
        if (rights.edit_rank && defaultBannedRights.edit_rank != rights.edit_rank) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString(R.string.UserRestrictionsNoEditTags));
        }
        if (rights.send_reactions && defaultBannedRights.send_reactions != rights.send_reactions) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString(R.string.UserRestrictionsNoSendReactions));
        }
        if (rights.change_info && defaultBannedRights.change_info != rights.change_info) {
            if (builder.length() != 0) {
                builder.append(", ");
            }
            builder.append(getString(R.string.UserRestrictionsNoChangeInfo));
        }
        if (builder.length() != 0) {
            builder.replace(0, 1, builder.substring(0, 1).toUpperCase());
            builder.append('.');
        }
        return builder.toString();
    }

    private void processDone() {
        if (type == TYPE_KICKED) {
            if (currentChat.creator && !ChatObject.isChannel(currentChat) && (selectedSlowmode != initialSlowmode || enablePrice) && info != null) {
                MessagesController.getInstance(currentAccount).convertToMegaGroup(getParentActivity(), chatId, this, param -> {
                    if (param != 0) {
                        chatId = param;
                        currentChat = MessagesController.getInstance(currentAccount).getChat(param);
                        processDone();
                    }
                });
                return;
            }
            String newBannedRights = ChatObject.getBannedRightsString(defaultBannedRights);
            if (!newBannedRights.equals(initialBannedRights)) {
                getMessagesController().setDefaultBannedRole(chatId, defaultBannedRights, ChatObject.isChannel(currentChat), this);
                TLGen_Chat chat = getMessagesController().getChat(chatId);
                if (chat != null) {
                    chat.default_banned_rights = defaultBannedRights;
                }
            }
            if (selectedSlowmode != initialSlowmode && info != null) {
                info.slowmode_seconds = getSecondsForIndex(selectedSlowmode);
                info.flags |= 131072;
                getMessagesController().setChannelSlowMode(chatId, info.slowmode_seconds);
            }

            if (enablePrice != initialEnablePrice || enablePrice && initialStarsPrice != starsPrice) {
                final TLMethod_channels_updatePaidMessagesPrice req = new TLMethod_channels_updatePaidMessagesPrice();
                req.channel = getMessagesController().getInputChannel(chatId);
                req.send_paid_messages_stars = enablePrice ? starsPrice : 0;
                getConnectionsManager().sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {

                }));

                final TLGen_Chat chat = getMessagesController().getChat(chatId);
                if (chat != null) {
                    if (enablePrice) {
                        chat.flags2 |= 16384;
                        chat.send_paid_messages_stars = starsPrice;
                    } else {
                        chat.flags2 &=~ 16384;
                        chat.send_paid_messages_stars = 0;
                    }
                    getMessagesController().putChat(chat, true);
                }
            }

            if (hasNotRestrictBoostersChanges()) {
                boolean isEnabledNotRestrictBoosters = this.isEnabledNotRestrictBoosters && isNotRestrictBoostersVisible();
                if (isEnabledNotRestrictBoosters && notRestrictBoosters == 0) {
                    getMessagesController().setBoostsToUnblockRestrictions(chatId, 1);
                } else if (!isEnabledNotRestrictBoosters && notRestrictBoosters != 0) {
                    getMessagesController().setBoostsToUnblockRestrictions(chatId, 0);
                } else {
                    getMessagesController().setBoostsToUnblockRestrictions(chatId, notRestrictBoosters);
                }
            }
        } else if (type == TYPE_ADMIN) {
            if (signatures != initialSignatures || (signatures && profiles) != initialProfiles) {
                getMessagesController().toggleChannelSignatures(chatId, signatures, signatures && profiles);
            }
        }

        finishFragment();
    }

    private boolean hasNotRestrictBoostersChanges() {
        boolean isEnabledNotRestrictBoosters = this.isEnabledNotRestrictBoosters && isNotRestrictBoostersVisible();
        return info != null && (info.boosts_unrestrict != notRestrictBoosters
                || (isEnabledNotRestrictBoosters && notRestrictBoosters == 0)
                || (!isEnabledNotRestrictBoosters && notRestrictBoosters != 0));
    }

    private boolean isNotRestrictBoostersVisible() {
        return currentChat.megagroup && !currentChat.gigagroup && ChatObject.canUserDoAdminAction(currentChat,ChatObject.ACTION_DELETE_MESSAGES) &&
                (selectedSlowmode > 0 || defaultBannedRights.send_plain || defaultBannedRights.send_media || defaultBannedRights.send_photos || defaultBannedRights.send_videos
                        || defaultBannedRights.send_stickers || defaultBannedRights.send_audios || defaultBannedRights.send_docs
                        || defaultBannedRights.send_voices || defaultBannedRights.send_roundvideos || defaultBannedRights.embed_links || defaultBannedRights.send_polls || defaultBannedRights.send_reactions);
    }

    public void setInfo(TLGen_ChatFull chatFull) {
        info = chatFull;
        if (info != null) {
            selectedSlowmode = initialSlowmode = getCurrentSlowmode();
            isEnabledNotRestrictBoosters = info.boosts_unrestrict > 0;
            notRestrictBoosters = info.boosts_unrestrict;

            final TLGen_Chat chat = getMessagesController().getChat(chatId);
            final long stars = chat == null ? 0 : chat.send_paid_messages_stars;
            initialEnablePrice = enablePrice = stars > 0;
            initialStarsPrice = starsPrice = Utilities.clamp(stars > 0 ? stars : 10, getMessagesController().config.starsPaidMessageAmountMax.get(), 1);
        }
    }

    private boolean canCacheAdministrators() {
        return type == TYPE_ADMIN && selectType == SELECT_TYPE_MEMBERS && !transfer && ignoredUsers == null
                && info != null && ChatObject.isChannel(currentChat) && ChatObject.hasAdminRights(currentChat)
                && participantsOwnerUserId != 0 && participantsOwnerUserId == getUserConfig().getClientUserId();
    }

    private boolean hasCurrentCachedAdministrators(CachedAdminList cached) {
        if (cached.account != currentAccount || cached.userId != participantsOwnerUserId || cached.chatId != chatId
                || cached.adminsCount != info.admins_count) return false;
        for (TLObject object : cached.participants) {
            long peerId = getParticipantPeerId(object);
            if (peerId == 0 || getMessagesController().getAdminInChannel(peerId, chatId) != object
                    || (peerId > 0 ? getMessagesController().getUser(peerId) == null : getMessagesController().getChat(-peerId) == null)) return false;
        }
        return getMessagesController().isChannelAdminsLoaded(chatId);
    }

    private void restoreCachedAdministrators() {
        if (firstLoaded || !canCacheAdministrators()) return;
        CachedAdminList cached = cachedAdminLists.get(info);
        if (cached == null) return;
        if (!hasCurrentCachedAdministrators(cached)) {
            cachedAdminLists.remove(info);
            return;
        }
        participants.addAll(cached.participants);
        for (TLObject object : participants) participantsMap.put(getParticipantPeerId(object), object);
        participantsOffset = cached.offset;
        participantsEndReached = true;
        firstLoaded = true;
        sortAdmins(participants);
        updateRows();
    }

    private void rememberCachedAdministrators() {
        if (type != TYPE_ADMIN || info == null || participantsOwnerUserId == 0
                || participantsOwnerUserId != getUserConfig().getClientUserId()) return;
        cachedAdminLists.remove(info);
        if (!canCacheAdministrators()) return;
        if (!firstLoaded || !participantsEndReached || participants.isEmpty() || participants.size() > 200
                || info.admins_count > 0 && info.admins_count != participants.size()) return;
        CachedAdminList cached = new CachedAdminList(currentAccount, participantsOwnerUserId, chatId,
                info.admins_count, participantsOffset, participants);
        if (!hasCurrentCachedAdministrators(cached)) return;
        if (cachedAdminLists.size() >= MAX_CACHED_ADMIN_LISTS) {
            java.util.Iterator<TLGen_ChatFull> entries = cachedAdminLists.keySet().iterator();
            if (entries.hasNext()) {
                entries.next();
                entries.remove();
            }
        }
        cachedAdminLists.put(info, cached);
    }
    @Override
    public boolean needDelayOpenAnimation() {
        return !firstLoaded && !participantsLoadFailed;
    }

    public static int getChannelAdminParticipantType(TLObject participant) {
        if (participant instanceof TLRPC.TL_channelParticipantCreator || participant instanceof TLRPC.TL_channelParticipantSelf || participant instanceof TLRPC.TL_chatParticipantCreator) {
            return 0;
        } else if (participant instanceof TLRPC.TL_channelParticipantAdmin || participant instanceof TLRPC.TL_channelParticipant || participant instanceof TLRPC.TL_chatParticipantAdmin || participant instanceof TLRPC.TL_chatParticipant) {
            return 1;
        } else {
            return 2;
        }
    }

    private void loadChatParticipants(int offset, int count) {
        if (isFinished || participantsDestroyed) {
            return;
        }
        if (loadingUsers) {
            if (offset == 0) participantsRefreshPending = true;
            return;
        }
        if (offset == 0) {
            lastParticipantsPageOffset = -1;
            contactsEndReached = false;
            botsEndReached = false;
        }
        loadChatParticipants(offset, count, offset == 0);
    }
    private void cancelParticipantsViewportCheck() {
        if (participantsViewportCheck != null) {
            if (listView != null) {
                listView.removeCallbacks(participantsViewportCheck);
            }
            participantsViewportCheck = null;
        }
    }
    private void scheduleParticipantsViewportCheck() {
        if (participantsViewportCheck != null || isFinished || participantsDestroyed || isPaused || searching || listView == null) {
            return;
        }
        RecyclerListView target = listView;
        participantsViewportCheck = () -> {
            participantsViewportCheck = null;
            if (listView == target) {
                loadNextParticipantsPage(true);
            }
        };
        target.post(participantsViewportCheck);
    }
    private void loadNextParticipantsPage(boolean underfilledOnly) {
        if (isFinished || participantsDestroyed || isPaused || searching || listView == null || layoutManager == null ||
                !ChatObject.isChannel(currentChat) || isCommunity || listView.getAdapter() != listViewAdapter ||
                !firstLoaded || loadingUsers || participantsLoadFailed || participantsEndReached ||
                participantsOffset <= 0 || participantsOffset <= lastParticipantsPageOffset ||
                !listView.isAttachedToWindow() || listView.getHeight() <= listView.getPaddingTop() + listView.getPaddingBottom() ||
                listView.isComputingLayout() || listView.hasPendingAdapterUpdates()) {
            return;
        }
        if (underfilledOnly) {
            if (listView.canScrollVertically(1) || listView.canScrollVertically(-1)) {
                return;
            }
        } else if (layoutManager.findLastVisibleItemPosition() < rowCount - 10) {
            return;
        }
        lastParticipantsPageOffset = participantsOffset;
        loadChatParticipants(participantsOffset, 200);
    }
    private void updateParticipantsLoadState() {
        if (retryItem != null) {
            retryItem.setVisibility(participantsLoadFailed && !loadingUsers && !searching ? View.VISIBLE : View.GONE);
        }
        if (emptyView != null) {
            boolean showError = participantsLoadFailed && !searching;
            emptyView.title.setText(getString(showError ? R.string.ErrorOccurred : R.string.NoResult));
            emptyView.subtitle.setText(getString(showError ? R.string.TryAgain : R.string.SearchEmptyViewFilteredSubtitle2));
            if (!searching) {
                emptyView.showProgress(!isParticipantCategory() && loadingUsers, openTransitionStarted);
            }
            if (isParticipantCategory() && listView != null) {
                boolean hideLoading = !searching && !firstLoaded && (loadingUsers || !participantsLoadFailed);
                listView.setEmptyView(hideLoading ? null : emptyView);
            }
        }
    }

    private boolean isParticipantCategory() {
        return type == TYPE_ADMIN || type == TYPE_USERS || type == TYPE_KICKED || type == TYPE_BANNED;
    }

    private boolean shouldAnimateFirstParticipantList(boolean wasLoaded, boolean successful) {
        return isParticipantCategory() && !wasLoaded && successful
                && (!participants.isEmpty() || !contacts.isEmpty() || !bots.isEmpty())
                && !searching && listView != null && listView.getAdapter() == listViewAdapter
                && ListContentReveal.isMotionEnabled() && canPresentListContent(listView, true);
    }

    private ArrayList<TLMethod_channels_getParticipants> loadChatParticipantsRequests(int offset, int count, boolean reset) {
        TLMethod_channels_getParticipants req = new TLMethod_channels_getParticipants();
        ArrayList<TLMethod_channels_getParticipants> requests = new ArrayList<>();
        requests.add(req);
        req.channel = getMessagesController().getInputChannel(chatId);
        if (type == TYPE_BANNED) {
            req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsKicked();
        } else if (type == TYPE_ADMIN) {
            req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsAdmins();
        } else if (type == TYPE_USERS) {
            if (info != null && info.participants_count <= 200 && currentChat != null && currentChat.megagroup) {
                req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
            } else {
                if (selectType == SELECT_TYPE_ADMIN) {
                    if (!contactsEndReached) {
                        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsContacts();
                        contactsEndReached = true;
                        requests.addAll(loadChatParticipantsRequests(0, 200, false));
                    } else {
                        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
                    }
                } else {
                    if (!contactsEndReached) {
                        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsContacts();
                        contactsEndReached = true;
                        requests.addAll(loadChatParticipantsRequests(0, 200, false));
                    } else if (!botsEndReached) {
                        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsBots();
                        botsEndReached = true;
                        requests.addAll(loadChatParticipantsRequests(0, 200, false));
                    } else {
                        req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsRecent();
                    }
                }
            }
        } else if (type == TYPE_KICKED) {
            req.filter = new TLGen_ChannelParticipantsFilter_channelParticipantsBanned();
        }
        req.filter.q = "";
        req.offset = offset;
        req.limit = count;
        return requests;
    }

    private void appendParticipantRefreshRequests(ArrayList<TLMethod_channels_getParticipants> requests, int count, boolean reset) {
        if (!reset || participantsOffset <= count || count <= 0) {
            return;
        }
        TLMethod_channels_getParticipants first = null;
        for (TLMethod_channels_getParticipants request : requests) {
            if (!(request.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsContacts) &&
                    !(request.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsBots)) {
                first = request;
                break;
            }
        }
        if (first == null) {
            return;
        }
        for (int offset = count; offset < participantsOffset; offset += count) {
            TLMethod_channels_getParticipants request = new TLMethod_channels_getParticipants();
            request.channel = first.channel;
            request.filter = first.filter;
            request.offset = offset;
            request.limit = count;
            requests.add(request);
        }
    }
    private void loadChatParticipants(int offset, int count, boolean reset) {
        final boolean localParticipants = isCommunity && type == TYPE_USERS || !ChatObject.isChannel(currentChat);
        if (localParticipants && listView != null && (listView.isTouchInteractionActive()
                || listView.getScrollState() != RecyclerView.SCROLL_STATE_IDLE || listView.isComputingLayout())) {
            pendingParticipantsResponse = () -> loadChatParticipants(offset, count, reset);
            applyPendingParticipantsResponse.run();
            return;
        }
        final boolean localWasLoaded = firstLoaded;
        final DiffCallback localSavedState = localParticipants && listViewAdapter != null
                && (firstLoaded || isParticipantCategory() && !searching && ListContentReveal.isMotionEnabled()
                && canPresentListContent(listView, true)) ? saveState() : null;
        if (isCommunity && type == TYPE_USERS) {
            loadingUsers = false;
            firstLoaded = true;
            participants.clear();
            bots.clear();
            contacts.clear();
            participantsMap.clear();
            contactsMap.clear();
            botsMap.clear();

            final HashMap<String, ArrayList<TLGen_Contact>> usersSectionsDict = ContactsController.getInstance(currentAccount).usersSectionsDict;
            final ArrayList<String> sortedUsersSectionsArray = ContactsController.getInstance(currentAccount).sortedUsersSectionsArray;

            for (String section : sortedUsersSectionsArray) {
                final ArrayList<TLGen_Contact> contactsArr = usersSectionsDict.get(section);
                for (TLGen_Contact contact : contactsArr) {
                    TLGen_User user = getMessagesController().getUser(contact.user_id);
                    participants.add(user);
                }
            }

            if (localSavedState != null) {
                if (shouldAnimateFirstParticipantList(localWasLoaded, true)) pendingParticipantListAppearance = true;
                updateListAnimated(localSavedState);
            } else {
                updateRows();
                if (listViewAdapter != null) listViewAdapter.notifyDataSetChanged();
            }
        } else if (!ChatObject.isChannel(currentChat)) {
            if (info == null || info.participants == null) {
                loadingUsers = false;
                updateRows();
                if (listViewAdapter != null) {
                    listViewAdapter.notifyDataSetChanged();
                }
                updateParticipantsLoadState();
                return;
            }
            loadingUsers = false;
            firstLoaded = true;
            participants.clear();
            bots.clear();
            contacts.clear();
            participantsMap.clear();
            contactsMap.clear();
            botsMap.clear();
            if (type == TYPE_ADMIN) {
                if (info != null && info.participants != null) {
                    for (int a = 0, size = info.participants.participants.size(); a < size; a++) {
                        TLRPC.ChatParticipant participant = info.participants.participants.get(a);
                        if (participant instanceof TLRPC.TL_chatParticipantCreator || participant instanceof TLRPC.TL_chatParticipantAdmin) {
                            participants.add(participant);
                            participantsMap.put(participant.user_id, participant);
                        }
                    }
                }
            } else if (type == TYPE_USERS) {
                if (info != null && info.participants != null) {
                    long selfUserId = getUserConfig().clientUserId;
                    for (int a = 0, size = info.participants.participants.size(); a < size; a++) {
                        TLRPC.ChatParticipant participant = info.participants.participants.get(a);
                        if (selectType != SELECT_TYPE_MEMBERS && participant.user_id == selfUserId) {
                            continue;
                        }
                        if (ignoredUsers != null && ignoredUsers.indexOfKey(participant.user_id) >= 0) {
                            continue;
                        }
                        if (selectType == SELECT_TYPE_ADMIN) {
                            if (getContactsController().isContact(participant.user_id)) {
                                contacts.add(participant);
                                contactsMap.put(participant.user_id, participant);
                            } else if (!UserObject.isDeleted(getMessagesController().getUser(participant.user_id))) {
                                participants.add(participant);
                                participantsMap.put(participant.user_id, participant);
                            }
                        } else {
                            if (getContactsController().isContact(participant.user_id)) {
                                contacts.add(participant);
                                contactsMap.put(participant.user_id, participant);
                            } else {
                                TLGen_User user = getMessagesController().getUser(participant.user_id);
                                if (user != null && user.bot) {
                                    bots.add(participant);
                                    botsMap.put(participant.user_id, participant);
                                } else {
                                    participants.add(participant);
                                    participantsMap.put(participant.user_id, participant);
                                }
                            }
                        }
                    }
                }
            }
            if (localSavedState != null) {
                if (shouldAnimateFirstParticipantList(localWasLoaded, true)) pendingParticipantListAppearance = true;
                updateListAnimated(localSavedState);
            } else {
                updateRows();
                if (listViewAdapter != null) listViewAdapter.notifyDataSetChanged();
            }
        } else {
            if (!firstLoaded) ++participantLoadingPhase;
            loadingUsers = true;
            updateParticipantsLoadState();
            if (!firstLoaded) {
                updateRows();
                if (listViewAdapter != null) {
                    listViewAdapter.notifyDataSetChanged();
                }
            }
            final ArrayList<TLMethod_channels_getParticipants> requests = loadChatParticipantsRequests(offset, count, reset);
            appendParticipantRefreshRequests(requests, count, reset);
            final ArrayList<TLGen_channels_ChannelParticipants_channelParticipants> responses = new ArrayList<>();
            final Runnable onRequestsEnd = () -> {
                final DiffCallback savedState = saveState();
                final boolean wasLoaded = firstLoaded;
                boolean hadSuccessfulResponse = false;
                boolean hadFailedResponse = false;
                for (int i = 0; i < requests.size(); ++i) {
                    TLMethod_channels_getParticipants req = requests.get(i);
                    TLGen_channels_ChannelParticipants_channelParticipants res = responses.get(i);
                    if (req == null || res == null) {
                        hadFailedResponse = true;
                        if (req != null && req.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsContacts) {
                            contactsEndReached = false;
                        } else if (req != null && req.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsBots) {
                            botsEndReached = false;
                        }
                        continue;
                    }
                    boolean sectionFailed = false;
                    for (int j = 0; j < requests.size(); j++) {
                        if (requests.get(j).filter == req.filter && responses.get(j) == null) {
                            sectionFailed = true;
                            break;
                        }
                    }
                    if (sectionFailed) {
                        hadFailedResponse = true;
                        continue;
                    }
                    hadSuccessfulResponse = true;
                    getMessagesController().putUsers(res.users, false);
                    getMessagesController().putChats(res.chats, false);
                    long selfId = getUserConfig().getClientUserId();
                    ArrayList<TLObject> objects;
                    LongSparseArray<TLObject> map;
                    if (type == TYPE_USERS) {
                        if (req.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsContacts) {
                            objects = contacts;
                            map = contactsMap;
                        } else if (req.filter instanceof TLGen_ChannelParticipantsFilter_channelParticipantsBots) {
                            objects = bots;
                            map = botsMap;
                        } else {
                            objects = participants;
                            map = participantsMap;
                        }
                    } else {
                        objects = participants;
                        map = participantsMap;
                    }
                    if (req.offset == 0) {
                        if (type == TYPE_USERS && req == requests.get(0) && objects == participants) {
                            contacts.clear();
                            contactsMap.clear();
                            bots.clear();
                            botsMap.clear();
                        }
                        objects.clear();
                        map.clear();
                    }
                    if (objects == participants) {
                        participantsOffset = req.offset + res.participants.size();
                        participantsEndReached = res.participants.size() < req.limit || res.count > 0 && participantsOffset >= res.count;
                    }
                    for (int a = 0, size = res.participants.size(); a < size; a++) {
                        TLRPC.ChannelParticipant participant = res.participants.get(a);
                        long peerId = getParticipantPeerId(participant);
                        if (peerId == 0 || selectType != SELECT_TYPE_MEMBERS && peerId == selfId || map.get(peerId) != null) continue;
                        objects.add(participant);
                        map.put(peerId, participant);
                    }
                    if (type == TYPE_USERS) {
                        for (int a = 0, N = participants.size(); a < N; a++) {
                            TLObject object = participants.get(a);
                            if (!(object instanceof TLRPC.ChannelParticipant)) {
                                participants.remove(a);
                                a--;
                                N--;
                                continue;
                            }
                            long peerId = getParticipantPeerId(object);
                            boolean remove = false;
                            if (contactsMap.get(peerId) != null || botsMap.get(peerId) != null) {
                                remove = true;
                            } else if (selectType == SELECT_TYPE_ADMIN && peerId > 0 && UserObject.isDeleted(getMessagesController().getUser(peerId))) {
                                remove = true;
                            } else if (ignoredUsers != null && ignoredUsers.indexOfKey(peerId) >= 0) {
                                remove = true;
                            }
                            if (remove) {
                                participants.remove(a);
                                participantsMap.remove(peerId);
                                a--;
                                N--;
                            }
                        }
                    }
                    try {
                        if ((type == TYPE_BANNED || type == TYPE_KICKED || type == TYPE_USERS) && currentChat != null && currentChat.megagroup && info instanceof TLGen_ChatFull_channelFull && info.participants_count <= 200) {
                            sortUsers(objects);
                        } else if (type == TYPE_ADMIN) {
                            sortAdmins(participants);
                        }
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
                if (type == TYPE_ADMIN && hadSuccessfulResponse && !hadFailedResponse) {
                    LongSparseArray<TLRPC.ChannelParticipant> admins = new LongSparseArray<>();
                    for (TLObject object : participants) {
                        if (object instanceof TLRPC.ChannelParticipant) {
                            admins.put(getParticipantPeerId(object), (TLRPC.ChannelParticipant) object);
                        }
                    }
                    getMessagesController().processLoadedChannelAdmins(admins, chatId, false);
                }
                loadingUsers = false;
                participantsLoadFailed = hadFailedResponse;
                if (hadSuccessfulResponse) {
                    firstLoaded = true;
                }
                if (searchItem != null) {
                    int objectsCount = participants.size() + contacts.size() + bots.size();
                    boolean canSearch = ChatObject.isChannel(currentChat) || currentChat != null && currentChat.creator;
                    searchItem.setVisibility(canSearch && (type != TYPE_BANNED || firstLoaded && objectsCount > 5) ? View.VISIBLE : View.GONE);
                }
                if (listViewAdapter != null) {
                    if (!searching) {
                        listView.setAnimateEmptyView(openTransitionStarted, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
                    }
                    boolean animateFirstArrival = shouldAnimateFirstParticipantList(wasLoaded, hadSuccessfulResponse);
                    if (animateFirstArrival) pendingParticipantListAppearance = true;
                    if (wasLoaded || hasPresentedParticipantLoading() || animateFirstArrival) {
                        updateListAnimated(savedState);
                    } else {
                        updateRows();
                        listViewAdapter.notifyDataSetChanged();
                    }
                } else {
                    updateRows();
                }
                updateParticipantsLoadState();
                resumeDelayedFragmentAnimation();
                scheduleParticipantsViewportCheck();
            };
            AtomicInteger responsesReceived = new AtomicInteger(0);
            for (int i = 0; i < requests.size(); ++i) {
                responses.add(null);
                final int index = i;
                int reqId = getConnectionsManager().sendRequest(requests.get(index), (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                    if (isFinished || participantsDestroyed) {
                        return;
                    }
                    if (error == null && response instanceof TLGen_channels_ChannelParticipants_channelParticipants)
                        responses.set(index, (TLGen_channels_ChannelParticipants_channelParticipants) response);
                    responsesReceived.getAndIncrement();
                    if (responsesReceived.get() == requests.size()) {
                        pendingParticipantsResponse = onRequestsEnd;
                        applyPendingParticipantsResponse.run();
                    }
                }));
                getConnectionsManager().bindRequestToGuid(reqId, classGuid);
            }
        }
        if (localParticipants && firstLoaded) resumeDelayedFragmentAnimation();
    }
    private static long getParticipantPeerId(TLObject participant) {
        if (participant instanceof TLRPC.ChannelParticipant) {
            TLRPC.ChannelParticipant channelParticipant = (TLRPC.ChannelParticipant) participant;
            return channelParticipant.peer != null ? MessageObject.getPeerId(channelParticipant.peer) : channelParticipant.user_id;
        } else if (participant instanceof TLRPC.ChatParticipant) {
            return ((TLRPC.ChatParticipant) participant).user_id;
        } else if (participant instanceof TLGen_User) {
            return ((TLGen_User) participant).id;
        }
        return 0;
    }

    private void sortUsers(ArrayList<TLObject> objects) {
        int currentTime = getConnectionsManager().getCurrentTime();
        Collections.sort(objects, (lhs, rhs) -> {
            long peer1 = getParticipantPeerId(lhs);
            long peer2 = getParticipantPeerId(rhs);
            if (peer1 == 0 || peer2 == 0) {
                return peer1 == peer2 ? 0 : peer1 == 0 ? 1 : -1;
            }
            int status1 = 0;
            if (peer1 > 0) {
                TLGen_User user1 = getMessagesController().getUser(peer1);
                if (user1 != null && user1.status != null) {
                    if (user1.self) {
                        status1 = currentTime + 50000;
                    } else {
                        status1 = user1.status.expires;
                    }
                }
            } else {
                status1 = -100;
            }
            int status2 = 0;
            if (peer2 > 0) {
                TLGen_User user2 = getMessagesController().getUser(peer2);
                if (user2 != null && user2.status != null) {
                    if (user2.self) {
                        status2 = currentTime + 50000;
                    } else {
                        status2 = user2.status.expires;
                    }
                }
            } else {
                status2 = -100;
            }
            if (status1 > 0 && status2 > 0) {
                if (status1 > status2) {
                    return 1;
                } else if (status1 < status2) {
                    return -1;
                }
                return Long.compare(peer1, peer2);
            } else if (status1 < 0 && status2 < 0) {
                if (status1 > status2) {
                    return 1;
                } else if (status1 < status2) {
                    return -1;
                }
                return Long.compare(peer1, peer2);
            } else if (status1 < 0 && status2 > 0 || status1 == 0 && status2 != 0) {
                return -1;
            } else if (status2 < 0 && status1 > 0 || status2 == 0 && status1 != 0) {
                return 1;
            }
            return Long.compare(peer1, peer2);
        });
    }

    @Override
    public void onResume() {
        super.onResume();
        wakeListContentReveal(listView);
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        if (listViewAdapter != null) {
            listViewAdapter.notifyDataSetChanged();
        }
        applyPendingParticipantsResponse.run();
        if (emptyView != null) {
            emptyView.requestLayout();
        }
        scheduleParticipantsViewportCheck();
    }

    @Override
    public void onPause() {
        super.onPause();
        participantListOpening = false;
        participantListOpeningProgress = 0f;
        cancelParticipantsViewportCheck();
        suspendListContentReveal();
        settlePresentedContent(searchReveal);
        if (undoView != null) {
            undoView.hide(true, 0);
        }
    }

    @Override
    public void onBecomeFullyHidden() {
        listPresentationVisible = false;
        participantListOpening = false;
        participantListOpeningProgress = 0f;
        suspendListContentReveal();
        settlePresentedContent(searchReveal);
        if (undoView != null) {
            undoView.hide(true, 0);
        }
    }

    public int getSelectType() {
        return selectType;
    }

//    @Override
//    public void onTransitionAnimationStart(boolean isOpen, boolean backward) {
//        super.onTransitionAnimationStart(isOpen, backward);
//        if (isOpen) {
//            openTransitionStarted = true;
//        }
//    }

    @Override
    public void prepareFragmentToSlide(boolean topFragment, boolean beginSlide) {
        super.prepareFragmentToSlide(topFragment, beginSlide);
        if (beginSlide) {
            participantListOpening = false;
            participantListOpeningProgress = 0f;
        }
        suspendListContentReveal();
        if (topFragment && !beginSlide) wakeListContentReveal(listView);
    }

    @Override
    public void onTransitionAnimationStart(boolean isOpen, boolean backward) {
        super.onTransitionAnimationStart(isOpen, backward);
        listPresentationVisible = false;
        suspendListContentReveal();
        participantListOpening = isOpen && !backward;
        participantListOpeningProgress = 0f;
    }

    @Override
    public void onTransitionAnimationProgress(boolean isOpen, float progress) {
        super.onTransitionAnimationProgress(isOpen, progress);
        if (participantListOpening && isOpen) {
            participantListOpeningProgress = Float.isFinite(progress) ? Math.max(0f, Math.min(1f, progress)) : 0f;
        }
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        listPresentationVisible = true;
        participantListOpening = false;
        participantListOpeningProgress = 0f;
        wakeListContentReveal(listView);
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        listPresentationVisible = isOpen;
        participantListOpening = false;
        participantListOpeningProgress = 0f;
        if (isOpen) {
            openTransitionStarted = true;
            wakeListContentReveal(listView);
        }
        if (isOpen && !backward && needOpenSearch) {
            searchItem.getSearchField().requestFocus();
            AndroidUtilities.showKeyboard(searchItem.getSearchField());
            searchItem.setVisibility(View.GONE);
        }
    }

    private class SearchAdapter extends RecyclerListView.SelectionAdapter {

        private Context mContext;
        private ArrayList<Object> searchResult = new ArrayList<>();
        private LongSparseArray<TLObject> searchResultMap = new LongSparseArray<>();
        private ArrayList<CharSequence> searchResultNames = new ArrayList<>();
        private SearchAdapterHelper searchAdapterHelper;
        private Runnable searchRunnable;
        private int searchGeneration;
        private int totalCount = 0;
        private boolean searchInProgress;

        private int groupStartRow;
        private int contactsStartRow;
        private int globalStartRow;

        public SearchAdapter(Context context) {
            mContext = context;
            searchAdapterHelper = new SearchAdapterHelper(true);
            searchAdapterHelper.setDelegate(searchId -> {
                if (isFinished) {
                    return;
                }
                if (!searchAdapterHelper.isSearchInProgress()) {
                    int oldItemCount = getItemCount();
                    notifyDataSetChanged();
                    if (getItemCount() > oldItemCount) {
                        showItemsAnimated(oldItemCount);
                    }
                    if (!searchInProgress) {
                        if (getItemCount() == 0 && searchId != 0) {
                            emptyView.showProgress(false, true);
                        }
                    }
                }
            });
        }

        private void cancelSearch() {
            searchReveal.finish();
            searchGeneration++;
            searchInProgress = false;
            if (listView != null) {
                listView.cancelClickRunnables(true);
            }
            if (searchRunnable != null) {
                Utilities.searchQueue.cancelRunnable(searchRunnable);
                searchRunnable = null;
            }
            searchAdapterHelper.queryServerSearch(null, type != 0, false, true, false, false, ChatObject.isChannel(currentChat) ? chatId : 0, false, type, 0);
        }
        public void searchUsers(final String query) {
            cancelSearch();
            final int generation = searchGeneration;
            searchResult.clear();
            searchResultMap.clear();
            searchResultNames.clear();
            searchAdapterHelper.mergeResults(null);
            notifyDataSetChanged();

            if (!TextUtils.isEmpty(query)) {
                searchInProgress = true;
                emptyView.showProgress(true, true);
                Utilities.searchQueue.postRunnable(searchRunnable = () -> processSearch(query, generation), 300);
            }
        }

        private void processSearch(final String query, final int generation) {
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished || generation != searchGeneration) {
                    return;
                }
                searchRunnable = null;

                final ArrayList<TLObject> participantsCopy = !ChatObject.isChannel(currentChat) && info != null && info.participants != null ? new ArrayList<>(info.participants.participants) : null;
                final ArrayList<TLGen_Contact> contactsCopy = selectType == SELECT_TYPE_ADMIN ? new ArrayList<>(getContactsController().contacts) : null;

                Runnable addContacts = null;
                if (participantsCopy != null || contactsCopy != null) {
                    addContacts = () -> {
                        String search1 = query.trim().toLowerCase();
                        if (search1.length() == 0) {
                            updateSearchResults(generation, new ArrayList<>(), new LongSparseArray<>(), new ArrayList<>(), new ArrayList<>());
                            return;
                        }
                        String search2 = LocaleController.getInstance().getTranslitString(search1);
                        if (search1.equals(search2) || search2.length() == 0) {
                            search2 = null;
                        }
                        String[] search = new String[1 + (search2 != null ? 1 : 0)];
                        search[0] = search1;
                        if (search2 != null) {
                            search[1] = search2;
                        }
                        ArrayList<Object> resultArray = new ArrayList<>();
                        LongSparseArray<TLObject> resultMap = new LongSparseArray<>();
                        ArrayList<CharSequence> resultArrayNames = new ArrayList<>();
                        ArrayList<TLObject> resultArray2 = new ArrayList<>();

                        if (participantsCopy != null) {
                            for (int a = 0, N = participantsCopy.size(); a < N; a++) {
                                long peerId;
                                TLObject o = participantsCopy.get(a);
                                if (o instanceof TLRPC.ChatParticipant) {
                                    peerId = ((TLRPC.ChatParticipant) o).user_id;
                                } else if (o instanceof TLRPC.ChannelParticipant) {
                                    peerId = getParticipantPeerId(o);
                                } else {
                                    continue;
                                }
                                String name;
                                String username;
                                if (peerId > 0) {
                                    TLGen_User user = getMessagesController().getUser(peerId);
                                    if (user == null || user.id == getUserConfig().getClientUserId()) {
                                        continue;
                                    }
                                    name = UserObject.getUserName(user).toLowerCase();
                                    username = UserObject.getPublicUsername(user);
                                } else {
                                    TLGen_Chat chat = getMessagesController().getChat(-peerId);
                                    if (chat == null) {
                                        continue;
                                    }
                                    name = chat.title.toLowerCase();
                                    username = ChatObject.getPublicUsername(chat);
                                }

                                String tName = LocaleController.getInstance().getTranslitString(name);
                                if (name.equals(tName)) {
                                    tName = null;
                                }

                                int found = 0;
                                for (String q : search) {
                                    if (name.startsWith(q) || name.contains(" " + q) || tName != null && (tName.startsWith(q) || tName.contains(" " + q))) {
                                        found = 1;
                                    } else if (username != null && username.startsWith(q)) {
                                        found = 2;
                                    }

                                    if (found != 0) {
                                        resultArray2.add(o);
                                        break;
                                    }
                                }
                            }
                        }

                        if (contactsCopy != null) {
                            for (int a = 0; a < contactsCopy.size(); a++) {
                                TLGen_Contact contact = contactsCopy.get(a);
                                TLGen_User user = getMessagesController().getUser(contact.user_id);
                                if (user == null || user.id == getUserConfig().getClientUserId()) {
                                    continue;
                                }

                                String name = UserObject.getUserName(user).toLowerCase();
                                String tName = LocaleController.getInstance().getTranslitString(name);
                                if (name.equals(tName)) {
                                    tName = null;
                                }

                                int found = 0;
                                String username;
                                for (String q : search) {
                                    if (name.startsWith(q) || name.contains(" " + q) || tName != null && (tName.startsWith(q) || tName.contains(" " + q))) {
                                        found = 1;
                                    } else if ((username = UserObject.getPublicUsername(user)) != null && username.startsWith(q)) {
                                        found = 2;
                                    }

                                    if (found != 0) {
                                        if (found == 1) {
                                            resultArrayNames.add(AndroidUtilities.generateSearchName(user.first_name, user.last_name, q));
                                        } else {
                                            resultArrayNames.add(AndroidUtilities.generateSearchName("@" + UserObject.getPublicUsername(user), null, "@" + q));
                                        }
                                        resultArray.add(user);
                                        resultMap.put(user.id, user);
                                        break;
                                    }
                                }
                            }
                        }
                        updateSearchResults(generation, resultArray, resultMap, resultArrayNames, resultArray2);
                    };
                } else {
                    searchInProgress = false;
                }
                searchAdapterHelper.queryServerSearch(query, selectType != SELECT_TYPE_MEMBERS, false, true, false, false, ChatObject.isChannel(currentChat) ? chatId : 0, false, type, generation, 0, null);
                if (addContacts != null) {
                    Utilities.searchQueue.postRunnable(addContacts);
                }
            });
        }

        private void updateSearchResults(final int generation, final ArrayList<Object> users, final LongSparseArray<TLObject> usersMap, final ArrayList<CharSequence> names, final ArrayList<TLObject> participants) {
            AndroidUtilities.runOnUIThread(() -> {
                if (isFinished || !searching || generation != searchGeneration) {
                    return;
                }
                searchInProgress = false;
                searchResult = users;
                searchResultMap = usersMap;
                searchResultNames = names;
                searchAdapterHelper.mergeResults(searchResult);
                if (!ChatObject.isChannel(currentChat)) {
                    ArrayList<TLObject> search = searchAdapterHelper.getGroupSearch();
                    search.clear();
                    search.addAll(participants);
                }
                int oldItemCount = getItemCount();
                notifyDataSetChanged();
                if (getItemCount() > oldItemCount) {
                    showItemsAnimated(oldItemCount);
                }
                if (!searchAdapterHelper.isSearchInProgress()) {
                    if (getItemCount() == 0) {
                        emptyView.showProgress(false, true);
                    }
                }
            });
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() != 1;
        }

        @Override
        public int getItemCount() {
            return totalCount;
        }

        @Override
        public void notifyDataSetChanged() {
            if (listView != null && (searching || listView.getAdapter() == this)) {
                listView.cancelClickRunnables(true);
            }
            totalCount = 0;
            int count = searchAdapterHelper.getGroupSearch().size();
            if (count != 0) {
                groupStartRow = 0;
                totalCount += count + 1;
            } else {
                groupStartRow = -1;
            }
            count = searchResult.size();
            if (count != 0) {
                contactsStartRow = totalCount;
                totalCount += count + 1;
            } else {
                contactsStartRow = -1;
            }
            count = searchAdapterHelper.getGlobalSearch().size();
            if (count != 0) {
                globalStartRow = totalCount;
                totalCount += count + 1;
            } else {
                globalStartRow = -1;
            }
            if (searching && listView != null && listView.getAdapter() != searchListViewAdapter) {
                listView.setAnimateEmptyView(true, RecyclerListView.EMPTY_VIEW_ANIMATION_TYPE_ALPHA);
                listView.setAdapter(searchListViewAdapter);
                listView.setFastScrollVisible(false);
                listView.setVerticalScrollBarEnabled(true);
            }
            super.notifyDataSetChanged();
        }

        public void removeUserId(long userId) {
            searchAdapterHelper.removeUserId(userId);
            Object object = searchResultMap.get(userId);
            int index = object == null ? -1 : searchResult.indexOf(object);
            if (index >= 0) {
                searchResult.remove(index);
                searchResultNames.remove(index);
            }
            searchResultMap.remove(userId);
            notifyDataSetChanged();
        }

        public TLObject getItem(int i) {
            if (i < 0 || i >= totalCount) {
                return null;
            }
            int count = searchAdapterHelper.getGroupSearch().size();
            if (count != 0) {
                if (count + 1 > i) {
                    if (i == 0) {
                        return null;
                    } else {
                        return searchAdapterHelper.getGroupSearch().get(i - 1);
                    }
                } else {
                    i -= count + 1;
                }
            }
            count = searchResult.size();
            if (count != 0) {
                if (count + 1 > i) {
                    if (i == 0) {
                        return null;
                    } else {
                        return (TLObject) searchResult.get(i - 1);
                    }
                } else {
                    i -= count + 1;
                }
            }
            count = searchAdapterHelper.getGlobalSearch().size();
            if (count != 0) {
                if (count + 1 > i) {
                    if (i == 0) {
                        return null;
                    } else {
                        return searchAdapterHelper.getGlobalSearch().get(i - 1);
                    }
                }
            }
            return null;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case 0:
                    ManageChatUserCell manageChatUserCell = new ManageChatUserCell(mContext, 2, 2, selectType == SELECT_TYPE_MEMBERS);
                    manageChatUserCell.setUsernameSubtitle();
                    manageChatUserCell.setDelegate((cell, click) -> {
                        if (click && listView.getAdapter() != SearchAdapter.this) {
                            return false;
                        }
                        TLObject object = click ? getItem(listView.getChildAdapterPosition(cell)) : (TLObject) cell.getTag();
                        if (object instanceof TLRPC.ChannelParticipant) {
                            TLRPC.ChannelParticipant participant = (TLRPC.ChannelParticipant) object;
                            return createMenuForParticipant(participant, !click, cell);
                        } else {
                            return false;
                        }
                    });
                    view = manageChatUserCell;
                    break;
                case 1:
                default:
                    view = new GraySectionCell(mContext, 26, resourceProvider);
                    view.setBackground(null);
                    break;
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            switch (holder.getItemViewType()) {
                case 0: {
                    TLObject object = getItem(position);
                    TLObject peerObject;
                    String un = null;
                    if (object instanceof TLGen_User) {
                        peerObject = object;
                    } else if (object instanceof TLRPC.ChannelParticipant) {
                        long peerId = getParticipantPeerId(object);
                        if (peerId >= 0) {
                            TLGen_User user = getMessagesController().getUser(peerId);
                            if (user != null) {
                                un = UserObject.getPublicUsername(user);
                            }
                            peerObject = user;
                        } else {
                            TLGen_Chat chat = getMessagesController().getChat(-peerId);
                            if (chat != null) {
                                un = ChatObject.getPublicUsername(chat);
                            }
                            peerObject = chat;
                        }
                    } else if (object instanceof TLRPC.ChatParticipant) {
                        peerObject = getMessagesController().getUser(((TLRPC.ChatParticipant) object).user_id);
                    } else {
                        return;
                    }

                    CharSequence username = null;
                    CharSequence name = null;

                    int count = searchAdapterHelper.getGroupSearch().size();
                    boolean ok = false;
                    String nameSearch = null;
                    if (count != 0) {
                        if (count + 1 > position) {
                            nameSearch = searchAdapterHelper.getLastFoundChannel();
                            ok = true;
                        } else {
                            position -= count + 1;
                        }
                    }
                    if (!ok) {
                        count = searchResult.size();
                        if (count != 0) {
                            if (count + 1 > position) {
                                ok = true;
                                name = searchResultNames.get(position - 1);
                                if (name != null && !TextUtils.isEmpty(un)) {
                                    if (name.toString().startsWith("@" + un)) {
                                        username = name;
                                        name = null;
                                    }
                                }
                            } else {
                                position -= count + 1;
                            }
                        }
                    }
                    if (!ok && un != null) {
                        count = searchAdapterHelper.getGlobalSearch().size();
                        if (count != 0) {
                            if (count + 1 > position) {
                                String foundUserName = searchAdapterHelper.getLastFoundUsername();
                                if (foundUserName.startsWith("@")) {
                                    foundUserName = foundUserName.substring(1);
                                }
                                try {
                                    int index;
                                    SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder();
                                    spannableStringBuilder.append("@");
                                    spannableStringBuilder.append(un);
                                    if ((index = AndroidUtilities.indexOfIgnoreCase(un, foundUserName)) != -1) {
                                        int len = foundUserName.length();
                                        if (index == 0) {
                                            len++;
                                        } else {
                                            index++;
                                        }
                                        spannableStringBuilder.setSpan(new ForegroundColorSpanThemable(Theme.key_windowBackgroundWhiteBlueText4), index, index + len, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                                    }
                                    username = spannableStringBuilder;
                                } catch (Exception e) {
                                    username = un;
                                    FileLog.e(e);
                                }
                            }
                        }
                    }

                    if (nameSearch != null && un != null) {
                        name = new SpannableStringBuilder(un);
                        int idx = AndroidUtilities.indexOfIgnoreCase(un, nameSearch);
                        if (idx != -1) {
                            ((SpannableStringBuilder) name).setSpan(new ForegroundColorSpanThemable(Theme.key_windowBackgroundWhiteBlueText4), idx, idx + nameSearch.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                        }
                    }

                    ManageChatUserCell userCell = (ManageChatUserCell) holder.itemView;
                    userCell.setTag(object);
                    userCell.setData(peerObject, name, username, false);

                    break;
                }
                case 1: {
                    GraySectionCell sectionCell = (GraySectionCell) holder.itemView;
                    if (position == groupStartRow) {
                        if (type == TYPE_BANNED) {
                            sectionCell.setText(getString(R.string.ChannelBlockedUsers));
                        } else if (type == TYPE_KICKED) {
                            sectionCell.setText(getString(R.string.ChannelRestrictedUsers));
                        } else {
                            if (isChannel) {
                                sectionCell.setText(getString(R.string.ChannelSubscribers));
                            } else {
                                sectionCell.setText(getString(R.string.ChannelMembers));
                            }
                        }
                    } else if (position == globalStartRow) {
                        sectionCell.setText(getString(R.string.GlobalSearch));
                    } else if (position == contactsStartRow) {
                        sectionCell.setText(getString(R.string.Contacts));
                    }
                    break;
                }
            }
        }

        @Override
        public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if (holder.itemView instanceof ManageChatUserCell) {
                ((ManageChatUserCell) holder.itemView).recycle();
            }
        }

        @Override
        public int getItemViewType(int i) {
            if (i == globalStartRow || i == groupStartRow || i == contactsStartRow) {
                return 1;
            }
            return 0;
        }
    }

    private class ListAdapter extends RecyclerListView.SelectionAdapter {

        private Context mContext;

        public ListAdapter(Context context) {
            mContext = context;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int viewType = holder.getItemViewType();
            if (viewType == VIEW_TYPE_CHECK) {
                return true;
            }
            if (viewType == 7 || viewType == VIEW_TYPE_EXPANDABLE_SWITCH) {
                return ChatObject.canBlockUsers(currentChat);
            } else if (viewType == 0) {
                ManageChatUserCell cell = (ManageChatUserCell) holder.itemView;
                Object object = cell.getCurrentObject();
                if (type != TYPE_ADMIN && object instanceof TLGen_User) {
                    TLGen_User user = (TLGen_User) object;
                    if (user.self) {
                        return false;
                    }
                }
                return true;
            }
            int position = holder.getAdapterPosition();
            if (viewType == 0 || viewType == 2 || viewType == 6) {
                return true;
            }
            if (viewType == 12) {
                if (position == antiSpamRow) {
                    return ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_DELETE_MESSAGES);
                } else if (position == hideMembersRow) {
                    return ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_BLOCK_USERS);
                } else if (position == tagsRow) {
                    return true;
                }
            }
            if (viewType == VIEW_TYPE_INNER_CHECK) {
                return true;
            }
            return false;
        }

        @Override
        public int getItemCount() {
          /*  if (type == TYPE_KICKED && loadingUsers && !firstLoaded) {
                return 0;
            }*/
            return rowCount;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case 0:
                    ManageChatUserCell manageChatUserCell = new ManageChatUserCell(mContext, type == TYPE_BANNED || type == TYPE_KICKED ? 7 : 6, type == TYPE_BANNED || type == TYPE_KICKED ? 6 : 2, selectType == SELECT_TYPE_MEMBERS);
                    manageChatUserCell.setDelegate((cell, click) -> {
                        if (click && listView.getAdapter() != ListAdapter.this) {
                            return false;
                        }
                        int position = click ? listView.getChildAdapterPosition(cell) : RecyclerView.NO_POSITION;
                        if (click && position == RecyclerView.NO_POSITION) {
                            return false;
                        }
                        TLObject participant = click ? listViewAdapter.getItem(position) : (TLObject) cell.getTag();
                        return createMenuForParticipant(participant, !click, cell);
                    });
                    view = manageChatUserCell;
                    break;
                case 1:
                    view = new TextInfoPrivacyCell(mContext);
                    break;
                case 2:
                    view = new ManageChatTextCell(mContext);
                    break;
                case 3:
                    view = new ShadowSectionCell(mContext);
                    break;
                case 4:
                    view = new TextInfoPrivacyCell(mContext);
                    TextInfoPrivacyCell privacyCell = (TextInfoPrivacyCell) view;
                    if (isChannel) {
                        privacyCell.setText(getString(R.string.NoBlockedChannel2));
                    } else if (isCommunity) {
                        privacyCell.setText(getString(R.string.NoBlockedCommunity2));
                    } else {
                        privacyCell.setText(getString(R.string.NoBlockedGroup2));
                    }
                    break;
                case 5:
                    HeaderCell headerCell = new HeaderCell(mContext, Theme.key_windowBackgroundWhiteBlueHeader, 21, 11, false);
                    headerCell.setHeight(43);
                    view = headerCell;
                    break;
                case 6:
                    view = new TextSettingsCell(mContext);
                    break;
                case VIEW_TYPE_EXPANDABLE_SWITCH:
                case 7:
                    view = new TextCheckCell2(mContext);
                    break;
                case 8:
                    view = new GraySectionCell(mContext, 26, resourceProvider);
                    view.setBackground(null);
                    break;
                case 10:
                    view = new ParticipantLoadingCell(mContext);
                    break;
                case 11:
                    FlickerLoadingView flickerLoadingView = new FlickerLoadingView(mContext);
                    flickerLoadingView.setIsSingleCell(true);
                    flickerLoadingView.setViewType(FlickerLoadingView.USERS_TYPE);
                    flickerLoadingView.showDate(false);
                    flickerLoadingView.setUseHeaderOffset(false);
                    flickerLoadingView.setPaddingLeft(dp(5));
                    RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
                    lp.leftMargin = lp.rightMargin = dp(12);
                    lp.topMargin = dp(30);
                    flickerLoadingView.setLayoutParams(lp);
                    view = flickerLoadingView;
                    break;
                case 12:
                    TextCell textCell = new TextCell(mContext, 23, false, true, getResourceProvider());
                    textCell.heightDp = 50;
                    view = textCell;
                    break;
                case 9:
                default:
                    SlideChooseView chooseView = new SlideChooseView(mContext);
                    view = chooseView;
                    chooseView.setOptions(
                            selectedSlowmode,
                            getString("SlowmodeOff", R.string.SlowmodeOff),
                            LocaleController.formatString(R.string.SlowmodeSeconds, 5),
                            LocaleController.formatString(R.string.SlowmodeSeconds, 10),
                            LocaleController.formatString(R.string.SlowmodeSeconds, 30),
                            LocaleController.formatString(R.string.SlowmodeMinutes, 1),
                            LocaleController.formatString(R.string.SlowmodeMinutes, 5),
                            LocaleController.formatString(R.string.SlowmodeMinutes, 15),
                            LocaleController.formatString(R.string.SlowmodeHours, 1)
                    );
                    chooseView.setCallback(which -> {
                        if (info == null) {
                            return;
                        }
                        boolean needRowsUpdate = (selectedSlowmode > 0 && which == 0) || (selectedSlowmode == 0 && which > 0);
                        selectedSlowmode = which;
                        if (needRowsUpdate) {
                            DiffCallback diffCallback = saveState();
                            updateRows();
                            updateListAnimated(diffCallback);
                        }
                        listViewAdapter.notifyItemChanged(slowmodeInfoRow);
                    });
                    break;
                case VIEW_TYPE_NOT_RESTRICT_BOOSTERS_SLIDER: {
                    SlideChooseView slider = new SlideChooseView(mContext);
                    view = slider;
                    Drawable[] drawables = new Drawable[]{
                            ContextCompat.getDrawable(getContext(), R.drawable.mini_boost_profile_badge),
                            ContextCompat.getDrawable(getContext(), R.drawable.mini_boost_profile_badge2),
                            ContextCompat.getDrawable(getContext(), R.drawable.mini_boost_profile_badge2),
                            ContextCompat.getDrawable(getContext(), R.drawable.mini_boost_profile_badge2),
                            ContextCompat.getDrawable(getContext(), R.drawable.mini_boost_profile_badge2)
                    };
                    slider.setOptions(notRestrictBoosters > 0 ? (notRestrictBoosters - 1) : 0, drawables, "1", "2", "3", "4", "5");
                    slider.setCallback(which -> {
                        notRestrictBoosters = which + 1;
                    });
                    break;
                }
                case VIEW_TYPE_INNER_CHECK:
                    CheckBoxCell checkBoxCell = new CheckBoxCell(mContext, 4, 21, getResourceProvider());
                    checkBoxCell.getCheckBoxRound().setDrawBackgroundAsArc(14);
                    checkBoxCell.getCheckBoxRound().setColor(Theme.key_switch2TrackChecked, Theme.key_radioBackground, Theme.key_checkboxCheck);
                    checkBoxCell.setEnabled(true);
                    view = checkBoxCell;
                    break;
                case VIEW_TYPE_CHECK:
                    view = new TextCheckCell(mContext, getResourceProvider());
                    break;
                case VIEW_TYPE_SLIDER:
                    view = new SlideIntChooseView(mContext, getResourceProvider());
                    break;
            }
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            if (holder.itemView instanceof ParticipantLoadingCell) ((ParticipantLoadingCell) holder.itemView).bind();
            switch (holder.getItemViewType()) {
                case 0:
                    ManageChatUserCell userCell = (ManageChatUserCell) holder.itemView;
                    TLObject item = getItem(position);
                    userCell.setTag(item);
                    int lastRow;

                    boolean showJoined = false;
                    if (position >= participantsStartRow && position < participantsEndRow) {
                        lastRow = participantsEndRow;
                        showJoined = ChatObject.isChannel(currentChat) && !currentChat.megagroup;
                    } else if (position >= contactsStartRow && position < contactsEndRow) {
                        lastRow = contactsEndRow;
                        showJoined = ChatObject.isChannel(currentChat) && !currentChat.megagroup;
                    } else {
                        lastRow = botEndRow;
                    }

                    long peerId;
                    long kickedBy;
                    long promotedBy;
                    TLRPC.TL_chatBannedRights bannedRights;
                    boolean banned;
                    boolean creator;
                    boolean admin;
                    int joined;
                    if (item instanceof TLGen_User) {
                        peerId = ((TLGen_User) item).id;
                        kickedBy = 0;
                        promotedBy = 0;
                        bannedRights = null;
                        joined = 0;
                        banned = false;
                        creator = false;
                        admin = false;
                    } else if (item instanceof TLRPC.ChannelParticipant) {
                        TLRPC.ChannelParticipant participant = (TLRPC.ChannelParticipant) item;
                        peerId = getParticipantPeerId(participant);
                        kickedBy = participant.kicked_by;
                        promotedBy = participant.promoted_by;
                        bannedRights = participant.banned_rights;
                        joined = participant.date;
                        banned = participant instanceof TLRPC.TL_channelParticipantBanned;
                        creator = participant instanceof TLRPC.TL_channelParticipantCreator;
                        admin = participant instanceof TLRPC.TL_channelParticipantAdmin;
                    } else if (item instanceof TLRPC.ChatParticipant) {
                        TLRPC.ChatParticipant participant = (TLRPC.ChatParticipant) item;
                        peerId = participant.user_id;
                        joined = participant.date;
                        kickedBy = 0;
                        promotedBy = 0;
                        bannedRights = null;
                        banned = false;
                        creator = participant instanceof TLRPC.TL_chatParticipantCreator;
                        admin = participant instanceof TLRPC.TL_chatParticipantAdmin;
                    } else {
                        return;
                    }
                    TLObject object;
                    if (peerId > 0) {
                        object = getMessagesController().getUser(peerId);
                    } else {
                        object = getMessagesController().getChat(-peerId);
                    }
                    if (object != null) {
                        if (type == TYPE_KICKED) {
                            userCell.setData(object, null, formatUserPermissions(bannedRights), position != lastRow - 1);
                        } else if (type == TYPE_BANNED) {
                            String role = null;
                            if (banned) {
                                TLGen_User user1 = getMessagesController().getUser(kickedBy);
                                if (user1 != null) {
                                    role = LocaleController.formatString(R.string.UserRemovedBy, UserObject.getUserName(user1));
                                }
                            }
                            userCell.setData(object, null, role, position != lastRow - 1);
                        } else if (type == TYPE_ADMIN) {
                            String role = null;
                            if (creator) {
                                role = getString(R.string.ChannelCreator);
                            } else if (admin) {
                                TLGen_User user1 = getMessagesController().getUser(promotedBy);
                                if (user1 != null) {
                                    if (user1.id == peerId) {
                                        role = getString(R.string.ChannelAdministrator);
                                    } else {
                                        role = LocaleController.formatString(R.string.EditAdminPromotedBy, UserObject.getUserName(user1));
                                    }
                                }
                            }
                            userCell.setData(object, null, role, position != lastRow - 1);
                        } else if (type == TYPE_USERS) {
                            CharSequence status;
                            if (showJoined && joined != 0) {
                                status = LocaleController.formatJoined(joined);
                            } else {
                                status = null;
                            }
                            userCell.setData(object, null, status, position != lastRow - 1);
                        }
                    }
                    break;
                case 1:
                    TextInfoPrivacyCell privacyCell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == antiSpamInfoRow) {
                        privacyCell.setText(getString("ChannelAntiSpamInfo", R.string.ChannelAntiSpamInfo));
                    } else if (position == participantsInfoRow) {
                        if (type == TYPE_BANNED || type == TYPE_KICKED) {
                            if (isChannel) {
                                privacyCell.setText(getString(R.string.NoBlockedChannel2));
                            } else if (isCommunity) {
                                privacyCell.setText(getString(R.string.NoBlockedCommunity2));
                            } else {
                                privacyCell.setText(getString(R.string.NoBlockedGroup2));
                            }
                        } else if (type == TYPE_ADMIN) {
                            if (addNewRow != -1) {
                                if (isChannel) {
                                    privacyCell.setText(getString("ChannelAdminsInfo", R.string.ChannelAdminsInfo));
                                } else {
                                    privacyCell.setText(getString("MegaAdminsInfo", R.string.MegaAdminsInfo));
                                }
                            } else {
                                privacyCell.setText("");
                            }
                        } else if (type == TYPE_USERS) {
                            if (!isChannel || selectType != SELECT_TYPE_MEMBERS) {
                                privacyCell.setText("");
                            } else {
                                privacyCell.setText(getString("ChannelMembersInfo", R.string.ChannelMembersInfo));
                            }
                        }
                    } else if (position == slowmodeInfoRow) {
                        int seconds = getSecondsForIndex(selectedSlowmode);
                        if (info == null || seconds == 0) {
                            privacyCell.setText(getString(R.string.SlowmodeInfoOff));
                        } else {
                            privacyCell.setText(LocaleController.formatString(R.string.SlowmodeInfoSelected, formatSeconds(seconds)));
                        }
                    } else if (position == payInfoRow) {
                        privacyCell.setText(getString(R.string.GroupMessagesChargePriceInfo));
                    } else if (position == priceInfoRow) {
                        final float revenuePercent = getMessagesController().config.starsPaidMessageCommissionPermille.get() / 1000.0f;
                        final String income = String.valueOf((int) ((starsPrice * revenuePercent / 1000.0 * getMessagesController().config.starsUsdWithdrawRate1000.get())) / 100.0);
                        privacyCell.setText(LocaleController.formatString(R.string.GroupMessagesPriceInfo, percents(getMessagesController().config.starsPaidMessageCommissionPermille.get()), income));
                    } else if (position == hideMembersInfoRow) {
                        privacyCell.setText(getString(R.string.ChannelHideMembersInfo));
                    } else if (position == tagsInfoRow) {
                        privacyCell.setText(getString(R.string.ChannelMemberTagsInfo));
                    }else if (position == gigaInfoRow) {
                        privacyCell.setText(getString(R.string.BroadcastGroupConvertInfo));
                    } else if (position == dontRestrictBoostersInfoRow) {
                        if (isEnabledNotRestrictBoosters) {
                            privacyCell.setText(getString(R.string.GroupNotRestrictBoostersInfo2));
                        } else {
                            privacyCell.setText(getString(R.string.GroupNotRestrictBoostersInfo));
                        }
                    } else if (position == signMessagesInfoRow) {
                        privacyCell.setText(getString(signatures ? R.string.ChannelSignProfilesInfo : R.string.ChannelSignInfo));
                    }
                    break;
                case 2:
                    ManageChatTextCell actionCell = (ManageChatTextCell) holder.itemView;
                    actionCell.setColors(Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteBlackText);
                    if (position == addNewRow) {
                        if (type == TYPE_KICKED) {
                            actionCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                            actionCell.setText(getString("ChannelAddException", R.string.ChannelAddException), null, R.drawable.msg_contact_add, participantsStartRow != -1);
                        } else if (type == TYPE_BANNED) {
                            actionCell.setText(getString("ChannelBlockUser", R.string.ChannelBlockUser), null, R.drawable.msg_user_remove, false);
                        } else if (type == TYPE_ADMIN) {
                            actionCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                            boolean showDivider = !(loadingUsers && !firstLoaded);
                            actionCell.setText(getString("ChannelAddAdmin", R.string.ChannelAddAdmin), null, R.drawable.msg_admin_add, showDivider);
                        } else if (type == TYPE_USERS) {
                            actionCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                            boolean showDivider = addNew2Row != -1 || (!(loadingUsers && !firstLoaded) && membersHeaderRow == -1 && !participants.isEmpty());
                            if (isChannel) {
                                actionCell.setText(getString(R.string.AddSubscriber), null, R.drawable.msg_contact_add, showDivider);
                            } else {
                                actionCell.setText(getString(R.string.AddMember), null, R.drawable.msg_contact_add, showDivider);
                            }
                        }
                    } else if (position == recentActionsRow) {
                        actionCell.setText(getString(R.string.EventLog), null, R.drawable.msg_log, antiSpamRow > recentActionsRow);
                    } else if (position == addNew2Row) {
                        actionCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                        boolean showDivider = !(loadingUsers && !firstLoaded) && membersHeaderRow == -1 && !participants.isEmpty();
                        actionCell.setText(getString("ChannelInviteViaLink", R.string.ChannelInviteViaLink), null, R.drawable.msg_link2, showDivider);
                    } else if (position == gigaConvertRow) {
                        actionCell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                        actionCell.setText(getString("BroadcastGroupConvert", R.string.BroadcastGroupConvert), null, R.drawable.msg_channel, false);
                    }
                    break;
                case 3:
                    break;
                case 5:
                    HeaderCell headerCell = (HeaderCell) holder.itemView;
                    if (position == restricted1SectionRow) {
                        if (type == TYPE_BANNED) {
                            int count = info != null ? info.kicked_count : participants.size();
                            if (count != 0) {
                                headerCell.setText(LocaleController.formatPluralString("RemovedUser", count));
                            } else {
                                headerCell.setText(getString(R.string.ChannelBlockedUsers));
                            }
                        } else {
                            headerCell.setText(getString(R.string.ChannelRestrictedUsers));
                        }
                    } else if (position == permissionsSectionRow) {
                        headerCell.setText(getString(isCommunity ? R.string.CommunityPermissionsHeader : R.string.ChannelPermissionsHeader));
                    } else if (position == slowmodeRow) {
                        headerCell.setText(getString(R.string.Slowmode));
                    } else if (position == gigaHeaderRow) {
                        headerCell.setText(getString(R.string.BroadcastGroup));
                    } else if (position == priceHeaderRow) {
                        headerCell.setText(getString(R.string.GroupMessagesPriceHeader));
                    }
                    break;
                case 6:
                    TextSettingsCell settingsCell = (TextSettingsCell) holder.itemView;
                    settingsCell.setTextAndValue(getString("ChannelBlacklist", R.string.ChannelBlacklist), String.format("%d", info != null ? info.kicked_count : 0), false);
                    break;
                case VIEW_TYPE_EXPANDABLE_SWITCH:
                case 7:
                    TextCheckCell2 checkCell = (TextCheckCell2) holder.itemView;
                    checkCell.getCheckBox().setDrawIconType(1);
                    checkCell.getCheckBox().setColors(Theme.key_fill_RedNormal, Theme.key_switch2TrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
                    boolean animated = checkCell.getTag() != null && (Integer) checkCell.getTag() == position;
                    checkCell.setTag(position);
                    if (position == changeInfoRow) {
                        checkCell.setTextAndCheck(getString(isCommunity ? R.string.CommunityAdminRightEditCommunityName : R.string.UserRestrictionsChangeInfo), !defaultBannedRights.change_info && !ChatObject.isPublic(currentChat), manageTopicsRow != -1, animated);
                    } else if (position == manageLinkedPeersRow) {
                        checkCell.setTextAndCheck(getString(R.string.CommunityAdminRightEditGroupList), !defaultBannedRights.manage_linked_peers, false, animated);
                    } else if (position == addUsersRow) {
                        checkCell.setTextAndCheck(getString("UserRestrictionsInviteUsers", R.string.UserRestrictionsInviteUsers), !defaultBannedRights.invite_users, true, animated);
                    } else if (position == pinMessagesRow) {
                        checkCell.setTextAndCheck(getString(R.string.UserRestrictionsPinMessages), !defaultBannedRights.pin_messages && !ChatObject.isPublic(currentChat), true, animated);
                    } else if (position == editTagRow) {
                        checkCell.setTextAndCheck(getString(R.string.UserRestrictionsEditTags), !defaultBannedRights.edit_rank, true, animated);
                    } else if (position == sendMessagesRow) {
                        checkCell.setTextAndCheck(getString("UserRestrictionsSendText", R.string.UserRestrictionsSendText), !defaultBannedRights.send_plain, true, animated);
                    } else if(position == dontRestrictBoostersRow) {
                        checkCell.setTextAndCheck(getString(R.string.GroupNotRestrictBoosters), isEnabledNotRestrictBoosters, false, animated);
                        checkCell.getCheckBox().setDrawIconType(0);
                        checkCell.getCheckBox().setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked, Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
                    } else if (position == sendMediaRow) {
                        int sentMediaCount = getSendMediaSelectedCount();
                        checkCell.setTextAndCheck(getString("UserRestrictionsSendMedia", R.string.UserRestrictionsSendMedia), sentMediaCount > 0, true, animated);
                        checkCell.setCollapseArrow(String.format(Locale.US, "%d/10", sentMediaCount), !sendMediaExpanded, new Runnable() {
                            @Override
                            public void run() {
                                boolean checked = !checkCell.isChecked();
                                checkCell.setChecked(checked);
                                setSendMediaEnabled(checked);
                            }
                        });
                    } else if (position == sendStickersRow) {
                        checkCell.setTextAndCheck(getString("UserRestrictionsSendStickers", R.string.UserRestrictionsSendStickers), !defaultBannedRights.send_stickers, true, animated);
                    } else if (position == embedLinksRow) {
                        checkCell.setTextAndCheck(getString("UserRestrictionsEmbedLinks", R.string.UserRestrictionsEmbedLinks), !defaultBannedRights.embed_links, true, animated);
                    } else if (position == sendPollsRow) {
                        checkCell.setTextAndCheck(getString("UserRestrictionsSendPollsShort", R.string.UserRestrictionsSendPollsShort), !defaultBannedRights.send_polls, true);
                    } else if (position == manageTopicsRow) {
                        checkCell.setTextAndCheck(getString("CreateTopicsPermission", R.string.CreateTopicsPermission), !defaultBannedRights.manage_topics, false, animated);
                    }
                    if ((position == pinMessagesRow || position == changeInfoRow) && ChatObject.isDiscussionGroup(currentAccount, chatId)) {
                        checkCell.setIcon(R.drawable.permission_locked);
                    } else if (ChatObject.canBlockUsers(currentChat)) {
                        if (position == addUsersRow && !ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_INVITE) ||
                                position == pinMessagesRow && !ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_PIN) ||
                                position == changeInfoRow && !ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_CHANGE_INFO) ||
                                position == manageTopicsRow && !ChatObject.canManageTopics(currentChat) ||
                                ChatObject.isPublic(currentChat) && (position == pinMessagesRow || position == changeInfoRow)) {
                            checkCell.setIcon(R.drawable.permission_locked);
                        } else {
                            checkCell.setIcon(0);
                        }
                    } else {
                        checkCell.setIcon(0);
                    }
                    break;
                case 8:
                    GraySectionCell sectionCell = (GraySectionCell) holder.itemView;
                    if (position == membersHeaderRow) {
                        if (ChatObject.isChannel(currentChat) && !currentChat.megagroup) {
                            sectionCell.setText(getString("ChannelOtherSubscribers", R.string.ChannelOtherSubscribers));
                        } else {
                            sectionCell.setText(getString("ChannelOtherMembers", R.string.ChannelOtherMembers));
                        }
                    } else if (position == botHeaderRow) {
                        sectionCell.setText(getString("ChannelBots", R.string.ChannelBots));
                    } else if (position == contactsHeaderRow) {
                        if (ChatObject.isChannel(currentChat) && !currentChat.megagroup) {
                            sectionCell.setText(getString("ChannelContacts", R.string.ChannelContacts));
                        } else {
                            sectionCell.setText(getString("GroupContacts", R.string.GroupContacts));
                        }
                    } else if (position == loadingHeaderRow) {
                        sectionCell.setText("");
                    }
                    break;
                case 11:
                    FlickerLoadingView flickerLoadingView = (FlickerLoadingView) holder.itemView;
                    if (type == TYPE_BANNED) {
                        flickerLoadingView.setItemsCount(info == null ? 1 : info.kicked_count);
                    } else {
                        flickerLoadingView.setItemsCount(1);
                    }
                    break;
                case 12:
                    TextCell textCell = (TextCell) holder.itemView;
                    if (position == antiSpamRow) {
                        textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_DELETE_MESSAGES) && (info == null || info.antispam || getParticipantsCount() >= getMessagesController().config.telegramAntispamGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                        textCell.setTextAndCheckAndIcon(getString("ChannelAntiSpam", R.string.ChannelAntiSpam), info != null && info.antispam, R.drawable.msg_policy, false);
                    } else if (position == hideMembersRow) {
                        textCell.getCheckBox().setIcon(ChatObject.canUserDoAdminAction(currentChat, ChatObject.ACTION_BLOCK_USERS) && (info == null || info.participants_hidden || getParticipantsCount() >= getMessagesController().config.hiddenMembersGroupSizeMin.get()) ? 0 : R.drawable.permission_locked);
                        textCell.setTextAndCheck(getString(R.string.ChannelHideMembers), info != null && info.participants_hidden, false);
                    } else if (position == tagsRow) {
                        textCell.getCheckBox().setIcon(0);
                        textCell.setTextAndCheck(getString(R.string.ChannelMemberTags), !(currentChat != null && currentChat.default_banned_rights != null && currentChat.default_banned_rights.edit_rank), false);
                    }
                    break;
                case VIEW_TYPE_INNER_CHECK:
                    CheckBoxCell checkBoxCell = (CheckBoxCell) holder.itemView;
                    animated = checkBoxCell.getTag() != null && (Integer) checkBoxCell.getTag() == position;
                    checkBoxCell.setTag(position);
                    if (position == sendMediaPhotosRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionPhotos", R.string.SendMediaPermissionPhotos), "", !defaultBannedRights.send_photos, true, animated);
                    } else if (position == sendMediaVideosRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionVideos", R.string.SendMediaPermissionVideos), "", !defaultBannedRights.send_videos, true, animated);
                    } else if (position == sendMediaStickerGifsRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionStickersGifs", R.string.SendMediaPermissionStickersGifs), "", !defaultBannedRights.send_stickers, true, animated);
                    } else if (position == sendMediaMusicRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionMusic", R.string.SendMediaPermissionMusic), "", !defaultBannedRights.send_audios, true, animated);
                    } else if (position == sendMediaFilesRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionFiles", R.string.SendMediaPermissionFiles), "", !defaultBannedRights.send_docs, true, animated);
                    } else if (position == sendMediaVoiceMessagesRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionVoice", R.string.SendMediaPermissionVoice), "", !defaultBannedRights.send_voices, true, animated);
                    } else if (position == sendMediaVideoMessagesRow) {
                        checkBoxCell.setText(getString("SendMediaPermissionRound", R.string.SendMediaPermissionRound), "", !defaultBannedRights.send_roundvideos, true, animated);
                    } else if (position == sendMediaEmbededLinksRow) {
                        checkBoxCell.setText(getString("SendMediaEmbededLinks", R.string.SendMediaEmbededLinks), "", !defaultBannedRights.embed_links && !defaultBannedRights.send_plain, true, animated);
                    } else if (position == sendReactionsRow) {
                        checkBoxCell.setText(getString(R.string.UserRestrictionsSendReactions), "", !defaultBannedRights.send_reactions, false, animated);
                    } else if (position == sendPollsRow) {
                        checkBoxCell.setText(getString("SendMediaPolls", R.string.SendMediaPolls), "", !defaultBannedRights.send_polls, true, animated);
                    } else
                    //  checkBoxCell.setText(getCheckBoxTitle(item.headerName, percents[item.index < 0 ? 8 : item.index], item.index < 0), AndroidUtilities.formatFileSize(item.size), selected, item.index < 0 ? !collapsed : !item.last);
                    checkBoxCell.setPad(1);
                    break;
                case VIEW_TYPE_CHECK:
                    TextCheckCell checkCell2 = (TextCheckCell) holder.itemView;
                    if (position == signMessagesRow) {
                        checkCell2.setTextAndCheck(getString(R.string.ChannelSignMessages), signatures, signatures);
                    } else if (position == signMessagesProfilesRow) {
                        checkCell2.setTextAndCheck(getString(R.string.ChannelSignMessagesWithProfile), profiles, false);
                    } else if (position == payRow) {
                        checkCell2.setTextAndCheck(getString(R.string.GroupMessagesChargePrice), enablePrice, false);
                    }
                    break;
                case VIEW_TYPE_SLIDER:
                    SlideIntChooseView cell = (SlideIntChooseView) holder.itemView;
                    if (position == priceRow) {
                        final int[] steps = SlideIntChooseView.cut(new int[] { 1, 10, 50, 100, 200, 250, 400, 500, 1000, 2500, 5000, 7500, 9000, 10_000 }, (int) getMessagesController().config.starsPaidMessageAmountMax.get());
                        cell.set((int) Utilities.clamp(starsPrice, getMessagesController().config.starsPaidMessageAmountMax.get(), 1), SlideIntChooseView.Options.make(1, steps, 20, (type, val) -> type == 0 ? LocaleController.formatPluralStringComma("Stars", val) : "" + val), newValue -> {
                            starsPrice = newValue;
                            AndroidUtilities.updateVisibleRow(listView, priceInfoRow);
                        });
                    }
                    break;
            }
        }

        @Override
        public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if (holder.itemView instanceof ManageChatUserCell) {
                ((ManageChatUserCell) holder.itemView).recycle();
            }
        }

        @Override
        public int getItemViewType(int position) {
            if (position == addNewRow || position == addNew2Row || position == recentActionsRow || position == gigaConvertRow) {
                return 2;
            } else if (position >= participantsStartRow && position < participantsEndRow ||
                    position >= botStartRow && position < botEndRow ||
                    position >= contactsStartRow && position < contactsEndRow) {
                return 0;
            } else if (position == addNewSectionRow || position == participantsDividerRow || position == participantsDivider2Row) {
                return 3;
            } else if (position == restricted1SectionRow || position == permissionsSectionRow || position == slowmodeRow || position == gigaHeaderRow || position == priceHeaderRow) {
                return 5;
            } else if (position == participantsInfoRow || position == slowmodeInfoRow || position == dontRestrictBoostersInfoRow || position == gigaInfoRow || position == antiSpamInfoRow || position == hideMembersInfoRow || position == tagsInfoRow || position == signMessagesInfoRow || position == payInfoRow || position == priceInfoRow) {
                return 1;
            } else if (position == blockedEmptyRow) {
                return 4;
            } else if (position == removedUsersRow) {
                return 6;
            } else if (position == changeInfoRow || position == addUsersRow || position == manageLinkedPeersRow || position == pinMessagesRow || position == editTagRow || position == sendMessagesRow ||
                    position == sendStickersRow || position == embedLinksRow || position == manageTopicsRow || position == dontRestrictBoostersRow) {
                return 7;
            } else if (position == membersHeaderRow || position == contactsHeaderRow || position == botHeaderRow || position == loadingHeaderRow) {
                return 8;
            } else if (position == slowmodeSelectRow) {
                return 9;
            } else if (position == loadingProgressRow) {
                return 10;
            } else if (position == loadingUserCellRow) {
                return 10;
            } else if (position == antiSpamRow || position == hideMembersRow || position == tagsRow) {
                return 12;
            } else if (isExpandableSendMediaRow(position)) {
                return VIEW_TYPE_INNER_CHECK;
            } else if (position == sendMediaRow) {
                return VIEW_TYPE_EXPANDABLE_SWITCH;
            } else if (position == dontRestrictBoostersSliderRow) {
                return VIEW_TYPE_NOT_RESTRICT_BOOSTERS_SLIDER;
            } else if (position == signMessagesRow || position == signMessagesProfilesRow || position == payRow) {
                return VIEW_TYPE_CHECK;
            } else if (position == priceRow) {
                return VIEW_TYPE_SLIDER;
            }
            return 0;
        }

        public TLObject getItem(int position) {
            if (position >= participantsStartRow && position < participantsEndRow) {
                return participants.get(position - participantsStartRow);
            } else if (position >= contactsStartRow && position < contactsEndRow) {
                return contacts.get(position - contactsStartRow);
            } else if (position >= botStartRow && position < botEndRow) {
                return bots.get(position - botStartRow);
            }
            return null;
        }
    }

    private void setSendMediaEnabled(boolean enabled) {
        defaultBannedRights.send_media = !enabled;
        defaultBannedRights.send_gifs = !enabled;
        defaultBannedRights.send_inline = !enabled;
        defaultBannedRights.send_games = !enabled;
        defaultBannedRights.send_photos = !enabled;
        defaultBannedRights.send_videos = !enabled;
        defaultBannedRights.send_stickers = !enabled;
        defaultBannedRights.send_audios = !enabled;
        defaultBannedRights.send_docs = !enabled;
        defaultBannedRights.send_voices = !enabled;
        defaultBannedRights.send_roundvideos = !enabled;
        defaultBannedRights.embed_links = !enabled;
        defaultBannedRights.send_polls = !enabled;
        defaultBannedRights.send_reactions = !enabled;
        AndroidUtilities.updateVisibleRows(listView);
        DiffCallback diffCallback = saveState();
        updateRows();
        updateListAnimated(diffCallback);
    }

    private boolean isExpandableSendMediaRow(int position) {
        return position == sendMediaPhotosRow || position == sendMediaVideosRow || position == sendMediaStickerGifsRow ||
                position == sendMediaMusicRow || position == sendMediaFilesRow || position == sendMediaVoiceMessagesRow ||
                position == sendReactionsRow ||
                position == sendMediaVideoMessagesRow || position == sendMediaEmbededLinksRow || position == sendPollsRow;
    }

    public DiffCallback saveState() {
        DiffCallback diffCallback = new DiffCallback();
        diffCallback.oldRowCount = rowCount;

        diffCallback.oldBotStartRow = botStartRow;
        diffCallback.oldBotEndRow = botEndRow;
        diffCallback.oldBots.clear();
        diffCallback.oldBots.addAll(bots);

        diffCallback.oldContactsEndRow = contactsEndRow;
        diffCallback.oldContactsStartRow = contactsStartRow;
        diffCallback.oldContacts.clear();
        diffCallback.oldContacts.addAll(contacts);

        diffCallback.oldParticipantsStartRow = participantsStartRow;
        diffCallback.oldParticipantsEndRow = participantsEndRow;
        diffCallback.oldParticipants.clear();
        diffCallback.oldParticipants.addAll(participants);

        diffCallback.fillPositions(diffCallback.oldPositionToItem);
        return diffCallback;
    }

    public void updateListAnimated(DiffCallback savedState) {
        if (batchingParticipantsUpdates) {
            updateRows();
            return;
        }
        if (listViewAdapter == null) {
            updateRows();
            return;
        }
        int position = RecyclerView.NO_POSITION;
        int top = 0;
        if (listView != null && listView.getAdapter() == listViewAdapter && layoutManager != null) {
            position = layoutManager.findFirstVisibleItemPosition();
            View view = layoutManager.findViewByPosition(position);
            if (view != null) {
                top = view.getTop() - listView.getPaddingTop();
            } else {
                position = RecyclerView.NO_POSITION;
            }
        }
        updateRows();
        savedState.fillPositions(savedState.newPositionToItem);
        DiffUtil.DiffResult result = DiffUtil.calculateDiff(savedState);
        result.dispatchUpdatesTo(listViewAdapter);
        if (position >= 0 && position < savedState.oldRowCount) {
            int nextPosition = result.convertOldPositionToNew(position);
            for (int distance = 1; nextPosition == RecyclerView.NO_POSITION && distance < savedState.oldRowCount; distance++) {
                if (position + distance < savedState.oldRowCount) {
                    nextPosition = result.convertOldPositionToNew(position + distance);
                }
                if (nextPosition == RecyclerView.NO_POSITION && position - distance >= 0) {
                    nextPosition = result.convertOldPositionToNew(position - distance);
                }
            }
            if (nextPosition != RecyclerView.NO_POSITION) {
                layoutManager.scrollToPositionWithOffset(nextPosition, top);
            }
        }
    }

    private class DiffCallback extends DiffUtil.Callback {

        int oldRowCount;
        SparseIntArray oldPositionToItem = new SparseIntArray();
        SparseIntArray newPositionToItem = new SparseIntArray();

        int oldParticipantsStartRow;
        int oldParticipantsEndRow;
        int oldContactsStartRow;
        int oldContactsEndRow;
        int oldBotStartRow;
        int oldBotEndRow;

        private ArrayList<TLObject> oldParticipants = new ArrayList<>();
        private ArrayList<TLObject> oldBots = new ArrayList<>();
        private ArrayList<TLObject> oldContacts = new ArrayList<>();

        @Override
        public int getOldListSize() {
            return oldRowCount;
        }

        @Override
        public int getNewListSize() {
            return rowCount;
        }

        @Override
        public boolean areItemsTheSame(int oldItemPosition, int newItemPosition) {
            TLObject oldParticipant = participantAt(oldItemPosition, true);
            TLObject newParticipant = participantAt(newItemPosition, false);
            if (oldParticipant != null || newParticipant != null) {
                return oldParticipant != null && newParticipant != null && sameParticipant(oldParticipant, newParticipant);
            }
            int oldItem = oldPositionToItem.get(oldItemPosition, -1);
            return oldItem != -1 && oldItem == newPositionToItem.get(newItemPosition, -1);
        }

        @Override
        public boolean areContentsTheSame(int oldItemPosition, int newItemPosition) {
            if (areItemsTheSame(oldItemPosition, newItemPosition)) {
                if (newItemPosition >= botStartRow && newItemPosition < botEndRow) {
                    return oldItemPosition >= oldBotStartRow && oldItemPosition < oldBotEndRow
                            && participantAt(oldItemPosition, true) == participantAt(newItemPosition, false);
                } else if (newItemPosition >= contactsStartRow && newItemPosition < contactsEndRow) {
                    return oldItemPosition >= oldContactsStartRow && oldItemPosition < oldContactsEndRow
                            && participantAt(oldItemPosition, true) == participantAt(newItemPosition, false);
                } else if (newItemPosition >= participantsStartRow && newItemPosition < participantsEndRow) {
                    return oldItemPosition >= oldParticipantsStartRow && oldItemPosition < oldParticipantsEndRow
                            && participantAt(oldItemPosition, true) == participantAt(newItemPosition, false);
                }
                if (restricted1SectionRow == newItemPosition) {
                    return false;
                }
                return true;
            }
            return false;
        }
        private TLObject participantAt(int position, boolean old) {
            int start = old ? oldBotStartRow : botStartRow;
            int end = old ? oldBotEndRow : botEndRow;
            ArrayList<TLObject> source = old ? oldBots : bots;
            if (position >= start && position < end) return source.get(position - start);
            start = old ? oldContactsStartRow : contactsStartRow;
            end = old ? oldContactsEndRow : contactsEndRow;
            source = old ? oldContacts : contacts;
            if (position >= start && position < end) return source.get(position - start);
            start = old ? oldParticipantsStartRow : participantsStartRow;
            end = old ? oldParticipantsEndRow : participantsEndRow;
            source = old ? oldParticipants : participants;
            return position >= start && position < end ? source.get(position - start) : null;
        }
        private boolean sameParticipant(TLObject oldParticipant, TLObject newParticipant) {
            long peerId = getParticipantPeerId(oldParticipant);
            return oldParticipant == newParticipant || peerId != 0 && peerId == getParticipantPeerId(newParticipant);
        }

        public void fillPositions(SparseIntArray sparseIntArray) {
            sparseIntArray.clear();
            int pointer = 0;
            put(++pointer, recentActionsRow, sparseIntArray);
            put(++pointer, antiSpamRow, sparseIntArray);
            put(++pointer, antiSpamInfoRow, sparseIntArray);
            put(++pointer, hideMembersRow, sparseIntArray);
            put(++pointer, hideMembersInfoRow, sparseIntArray);
            put(++pointer, tagsRow, sparseIntArray);
            put(++pointer, tagsInfoRow, sparseIntArray);
            put(++pointer, addNewRow, sparseIntArray);
            put(++pointer, addNew2Row, sparseIntArray);
            put(++pointer, addNewSectionRow, sparseIntArray);
            put(++pointer, restricted1SectionRow, sparseIntArray);
            put(++pointer, participantsDividerRow, sparseIntArray);
            put(++pointer, participantsDivider2Row, sparseIntArray);
            put(++pointer, gigaHeaderRow, sparseIntArray);
            put(++pointer, gigaConvertRow, sparseIntArray);
            put(++pointer, gigaInfoRow, sparseIntArray);
            put(++pointer, participantsInfoRow, sparseIntArray);
            put(++pointer, blockedEmptyRow, sparseIntArray);
            put(++pointer, permissionsSectionRow, sparseIntArray);
            put(++pointer, sendMessagesRow, sparseIntArray);
            put(++pointer, sendMediaRow, sparseIntArray);
            put(++pointer, sendMediaPhotosRow, sparseIntArray);
            put(++pointer, sendMediaVideosRow, sparseIntArray);
            put(++pointer, sendMediaStickerGifsRow, sparseIntArray);
            put(++pointer, sendMediaMusicRow, sparseIntArray);
            put(++pointer, sendMediaFilesRow, sparseIntArray);
            put(++pointer, sendMediaVoiceMessagesRow, sparseIntArray);
            put(++pointer, sendMediaVideoMessagesRow, sparseIntArray);
            put(++pointer, sendMediaEmbededLinksRow, sparseIntArray);
            put(++pointer, sendStickersRow, sparseIntArray);
            put(++pointer, sendPollsRow, sparseIntArray);
            put(++pointer, embedLinksRow, sparseIntArray);
            put(++pointer, addUsersRow, sparseIntArray);
            put(++pointer, manageLinkedPeersRow, sparseIntArray);
            put(++pointer, pinMessagesRow, sparseIntArray);
            put(++pointer, editTagRow, sparseIntArray);
            put(++pointer, sendReactionsRow, sparseIntArray);
            put(++pointer, manageTopicsRow, sparseIntArray);
            put(++pointer, changeInfoRow, sparseIntArray);
            put(++pointer, removedUsersRow, sparseIntArray);
            put(++pointer, contactsHeaderRow, sparseIntArray);
            put(++pointer, botHeaderRow, sparseIntArray);
            put(++pointer, membersHeaderRow, sparseIntArray);
            put(++pointer, slowmodeRow, sparseIntArray);
            put(++pointer, slowmodeSelectRow, sparseIntArray);
            put(++pointer, slowmodeInfoRow, sparseIntArray);
            put(++pointer, dontRestrictBoostersRow, sparseIntArray);
            put(++pointer, dontRestrictBoostersSliderRow, sparseIntArray);
            put(++pointer, dontRestrictBoostersInfoRow, sparseIntArray);
            put(++pointer, loadingProgressRow, sparseIntArray);
            put(++pointer, loadingUserCellRow, sparseIntArray);
            put(++pointer, loadingHeaderRow, sparseIntArray);
            put(++pointer, signMessagesRow, sparseIntArray);
            put(++pointer, signMessagesProfilesRow, sparseIntArray);
            put(++pointer, signMessagesInfoRow, sparseIntArray);
            put(++pointer, payRow, sparseIntArray);
            put(++pointer, payInfoRow, sparseIntArray);
            put(++pointer, priceHeaderRow, sparseIntArray);
            put(++pointer, priceRow, sparseIntArray);
            put(++pointer, priceInfoRow, sparseIntArray);
        }

        private void put(int id, int position, SparseIntArray sparseIntArray) {
            if (position >= 0) {
                sparseIntArray.put(position, id);
            }
        }
    }

    private int getSendMediaSelectedCount() {
        return getSendMediaSelectedCount(defaultBannedRights);
    }

    public static int getSendMediaSelectedCount(TLRPC.TL_chatBannedRights bannedRights) {
        int i = 0;
        if (!bannedRights.send_photos) {
            i++;
        }
        if (!bannedRights.send_videos) {
            i++;
        }
        if (!bannedRights.send_stickers) {
            i++;
        }
        if (!bannedRights.send_audios) {
            i++;
        }
        if (!bannedRights.send_docs) {
            i++;
        }
        if (!bannedRights.send_voices) {
            i++;
        }
        if (!bannedRights.send_roundvideos) {
            i++;
        }
        if (!bannedRights.embed_links && !bannedRights.send_plain) {
            i++;
        }
        if (!bannedRights.send_polls) {
            i++;
        }
        if (!bannedRights.send_reactions) {
            i++;
        }
        return i;
    }

    @Override
    public ArrayList<ThemeDescription> getThemeDescriptions() {
        ArrayList<ThemeDescription> themeDescriptions = new ArrayList<>();

        ThemeDescription.ThemeDescriptionDelegate cellDelegate = this::cellDelegateThemeColors;

        themeDescriptions.add(new ThemeDescription(listView, ThemeDescription.FLAG_CELLBACKGROUNDCOLOR, new Class[]{HeaderCell.class, ManageChatUserCell.class, ManageChatTextCell.class, TextCheckCell2.class, TextSettingsCell.class, SlideChooseView.class}, null, null, null, Theme.key_windowBackgroundWhite));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell2.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switch2Track));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{TextCheckCell2.class}, new String[]{"checkBox"}, null, null, null, Theme.key_switch2TrackChecked));

        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{ManageChatUserCell.class}, new String[]{"statusColor"}, null, null, cellDelegate, Theme.key_windowBackgroundWhiteGrayText));
        themeDescriptions.add(new ThemeDescription(listView, 0, new Class[]{ManageChatUserCell.class}, new String[]{"statusOnlineColor"}, null, null, cellDelegate, Theme.key_windowBackgroundWhiteBlueText));

        themeDescriptions.add(new ThemeDescription(emptyView.title, ThemeDescription.FLAG_TEXTCOLOR, null, null, null, null, Theme.key_windowBackgroundWhiteBlackText));
        themeDescriptions.add(new ThemeDescription(emptyView.subtitle, ThemeDescription.FLAG_TEXTCOLOR, null, null, null, null, Theme.key_windowBackgroundWhiteGrayText));


        return themeDescriptions;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }
    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public void onThemeColorsChanged() {
        try {
            super.onThemeColorsChanged();
            updateUserCellStatusColors();
            cellDelegateThemeColors();

        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void cellDelegateThemeColors() {
    }

    private int lastStatusColor, lastStatusOnlineColor;

    private void updateUserCellStatusColors() {
        try {
            if (listView == null) {
                return;
            }
            final int statusColor = Theme.getColor(Theme.key_windowBackgroundWhiteGrayText);
            final int statusOnlineColor = Theme.getColor(Theme.key_windowBackgroundWhiteBlueText);
            if (statusColor == lastStatusColor && statusOnlineColor == lastStatusOnlineColor) {
                return;
            }
            lastStatusColor = statusColor;
            lastStatusOnlineColor = statusOnlineColor;
            for (int list = 1; list < 4; list++) {
                final int count = list == 0 ? listView.getChildCount() : list == 1 ? listView.getHiddenChildCount() : list == 2 ? listView.getCachedChildCount() : listView.getAttachedScrapChildCount();
                for (int a = 0; a < count; a++) {
                    final View child = list == 0 ? listView.getChildAt(a) : list == 1 ? listView.getHiddenChildAt(a) : list == 2 ? listView.getCachedChildAt(a) : listView.getAttachedScrapChildAt(a);
                    if (child instanceof ManageChatUserCell) {
                        ((ManageChatUserCell) child).updateColors();
                    }
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @Override
    public void addThemeColorKeys(HashSet<Integer> keys) {
        super.addThemeColorKeys(keys);
        keys.add(Theme.key_avatar_backgroundPink);
        keys.add(Theme.key_avatar_backgroundBlue);
        keys.add(Theme.key_avatar_backgroundCyan);
        keys.add(Theme.key_avatar_backgroundGreen);
        keys.add(Theme.key_avatar_backgroundViolet);
        keys.add(Theme.key_avatar_backgroundOrange);
        keys.add(Theme.key_avatar_backgroundRed);
        keys.add(Theme.key_avatar_text);
        keys.add(Theme.key_windowBackgroundWhiteBlackText);
        keys.add(Theme.key_windowBackgroundWhiteBlueIcon);
        keys.add(Theme.key_windowBackgroundWhiteBlueButton);
        keys.add(Theme.key_windowBackgroundWhiteGrayIcon);
        keys.add(Theme.key_undo_infoColor);
        keys.add(Theme.key_undo_cancelColor);
        keys.add(Theme.key_undo_background);
        keys.add(Theme.key_windowBackgroundWhiteGrayText2);
        keys.add(Theme.key_windowBackgroundWhiteValueText);
        keys.add(Theme.key_graySectionText);
        keys.add(Theme.key_windowBackgroundWhiteBlueHeader);
        keys.add(Theme.key_windowBackgroundGrayShadow);
        keys.add(Theme.key_windowBackgroundWhiteGrayText4);
        keys.add(Theme.key_divider);
        keys.add(Theme.key_listSelector);
        keys.add(Theme.key_actionBarDefaultSelector);
        keys.add(Theme.key_actionBarDefaultTitle);
        keys.add(Theme.key_actionBarDefaultIcon);
        keys.add(Theme.key_actionBarDefault);
    }
}
