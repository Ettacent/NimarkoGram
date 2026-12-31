/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.SystemClock;
import android.util.Log;
import android.util.SparseArray;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.UiThread;
import androidx.collection.MutableIntList;

import app.nimarkogram.messenger.diagnostics.RawProxyDiagnostics;

import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.Components.AttachSheetDialog;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;

public class NotificationCenter {

    private final static long EXPIRE_NOTIFICATIONS_TIME = 5017;
    private static int totalEvents = 1;

    public static final int didReceiveNewMessages = totalEvents++;
    public static final int updateInterfaces = totalEvents++;
    public static final int dialogsNeedReload = totalEvents++;
    public static final int closeChats = totalEvents++;
    public static final int closeChatActivity = totalEvents++;
    public static final int closeProfileActivity = totalEvents++;
    public static final int messagesDeleted = totalEvents++;
    public static final int historyCleared = totalEvents++;
    public static final int messagesRead = totalEvents++;
    public static final int threadMessagesRead = totalEvents++;
    public static final int monoForumMessagesRead = totalEvents++;
    public static final int commentsRead = totalEvents++;
    public static final int changeRepliesCounter = totalEvents++;
    public static final int messagesDidLoad = totalEvents++;
    public static final int didLoadSponsoredMessages = totalEvents++;
    public static final int didLoadSendAsPeers = totalEvents++;
    public static final int updateDefaultSendAsPeer = totalEvents++;
    public static final int messagesDidLoadWithoutProcess = totalEvents++;
    public static final int loadingMessagesFailed = totalEvents++;
    public static final int messageReceivedByAck = totalEvents++;
    public static final int messageReceivedByServer = totalEvents++;
    public static final int messageReceivedByServer2 = totalEvents++;
    public static final int messageSendError = totalEvents++;
    public static final int forceImportContactsStart = totalEvents++;
    public static final int contactsDidLoad = totalEvents++;
    public static final int contactsImported = totalEvents++;
    public static final int hasNewContactsToImport = totalEvents++;
    public static final int channelNewsUpdated = totalEvents++;
    public static final int newsSettingsUpdated = totalEvents++;
    public static final int newsFeedRead = totalEvents++;
    public static final int chatDidCreated = totalEvents++;
    public static final int chatDidFailCreate = totalEvents++;
    public static final int chatInfoDidLoad = totalEvents++;
    public static final int chatInfoCantLoad = totalEvents++;
    public static final int mediaDidLoad = totalEvents++;
    public static final int mediaCountDidLoad = totalEvents++;
    public static final int mediaCountsDidLoad = totalEvents++;
    public static final int encryptedChatUpdated = totalEvents++;
    public static final int messagesReadEncrypted = totalEvents++;
    public static final int encryptedChatCreated = totalEvents++;
    public static final int dialogPhotosLoaded = totalEvents++;
    public static final int reloadDialogPhotos = totalEvents++;
    public static final int folderBecomeEmpty = totalEvents++;
    public static final int removeAllMessagesFromDialog = totalEvents++;
    public static final int notificationsSettingsUpdated = totalEvents++;
    public static final int blockedUsersDidLoad = totalEvents++;
    public static final int openedChatChanged = totalEvents++;
    public static final int didCreatedNewDeleteTask = totalEvents++;
    public static final int mainUserInfoChanged = totalEvents++;
    public static final int privacyRulesUpdated = totalEvents++;
    public static final int updateMessageMedia = totalEvents++;
    public static final int replaceMessagesObjects = totalEvents++;
    public static final int didSetPasscode = totalEvents++;
    public static final int passcodeDismissed = totalEvents++;
    public static final int twoStepPasswordChanged = totalEvents++;
    public static final int didSetOrRemoveTwoStepPassword = totalEvents++;
    public static final int didRemoveTwoStepPassword = totalEvents++;
    public static final int replyMessagesDidLoad = totalEvents++;
    public static final int didLoadPinnedMessages = totalEvents++;
    public static final int newSessionReceived = totalEvents++;
    public static final int didReceivedWebpages = totalEvents++;
    public static final int didReceivedWebpagesInUpdates = totalEvents++;
    public static final int stickersDidLoad = totalEvents++;
    public static final int diceStickersDidLoad = totalEvents++;
    public static final int featuredStickersDidLoad = totalEvents++;
    public static final int featuredEmojiDidLoad = totalEvents++;
    public static final int groupStickersDidLoad = totalEvents++;
    public static final int messagesReadContent = totalEvents++;
    public static final int botInfoDidLoad = totalEvents++;
    public static final int userInfoDidLoad = totalEvents++;
    public static final int pinnedInfoDidLoad = totalEvents++;
    public static final int botKeyboardDidLoad = totalEvents++;
    public static final int chatSearchResultsAvailable = totalEvents++;
    public static final int hashtagSearchUpdated = totalEvents++;
    public static final int chatSearchResultsLoading = totalEvents++;
    public static final int musicDidLoad = totalEvents++;
    public static final int moreMusicDidLoad = totalEvents++;
    public static final int needShowAlert = totalEvents++;
    public static final int needShowPlayServicesAlert = totalEvents++;
    public static final int didUpdateMessagesViews = totalEvents++;
    public static final int needReloadRecentDialogsSearch = totalEvents++;
    public static final int peerSettingsDidLoad = totalEvents++;
    public static final int wasUnableToFindCurrentLocation = totalEvents++;
    public static final int reloadHints = totalEvents++;
    public static final int reloadInlineHints = totalEvents++;
    public static final int reloadGuestBotHints = totalEvents++;
    public static final int reloadWebappsHints = totalEvents++;
    public static final int newDraftReceived = totalEvents++;
    public static final int recentDocumentsDidLoad = totalEvents++;
    public static final int needAddArchivedStickers = totalEvents++;
    public static final int archivedStickersCountDidLoad = totalEvents++;
    public static final int paymentFinished = totalEvents++;
    public static final int channelRightsUpdated = totalEvents++;
    public static final int openArticle = totalEvents++;
    public static final int articleClosed = totalEvents++;
    public static final int updateMentionsCount = totalEvents++;
    public static final int didUpdatePollResults = totalEvents++;
    public static final int chatOnlineCountDidLoad = totalEvents++;
    public static final int videoLoadingStateChanged = totalEvents++;
    public static final int newPeopleNearbyAvailable = totalEvents++;
    public static final int stopAllHeavyOperations = totalEvents++;
    public static final int startAllHeavyOperations = totalEvents++;
    public static final int stopSpoilers = totalEvents++;
    public static final int startSpoilers = totalEvents++;
    public static final int sendingMessagesChanged = totalEvents++;
    public static final int didUpdateReactions = totalEvents++;
    public static final int didUpdateExtendedMedia = totalEvents++;
    public static final int didVerifyMessagesStickers = totalEvents++;
    public static final int scheduledMessagesUpdated = totalEvents++;
    public static final int newSuggestionsAvailable = totalEvents++;
    public static final int didLoadChatInviter = totalEvents++;
    public static final int didLoadChatAdmins = totalEvents++;
    public static final int historyImportProgressChanged = totalEvents++;
    public static final int stickersImportProgressChanged = totalEvents++;
    public static final int stickersImportComplete = totalEvents++;
    public static final int dialogDeleted = totalEvents++;
    public static final int webViewResultSent = totalEvents++;
    public static final int voiceTranscriptionUpdate = totalEvents++;
    public static final int animatedEmojiDocumentLoaded = totalEvents++;
    public static final int recentEmojiStatusesUpdate = totalEvents++;
    public static final int updateSearchSettings = totalEvents++;
    public static final int updateTranscriptionLock = totalEvents++;
    public static final int businessMessagesUpdated = totalEvents++;
    public static final int quickRepliesUpdated = totalEvents++;
    public static final int quickRepliesDeleted = totalEvents++;
    public static final int bookmarkAdded = totalEvents++;
    public static final int starReactionAnonymousUpdate = totalEvents++;
    public static final int businessLinksUpdated = totalEvents++;
    public static final int businessLinkCreated = totalEvents++;
    public static final int needDeleteBusinessLink = totalEvents++;
    public static final int messageTranslated = totalEvents++;
    public static final int messageTranslating = totalEvents++;
    public static final int dialogIsTranslatable = totalEvents++;
    public static final int dialogTranslate = totalEvents++;
    public static final int didGenerateFingerprintKeyPair = totalEvents++;
    public static final int walletPendingTransactionsChanged = totalEvents++;
    public static final int walletSyncProgressChanged = totalEvents++;
    public static final int httpFileDidLoad = totalEvents++;
    public static final int httpFileDidFailedLoad = totalEvents++;
    public static final int didUpdateConnectionState = totalEvents++;
    public static final int fileUploaded = totalEvents++;
    public static final int fileUploadFailed = totalEvents++;
    public static final int fileUploadProgressChanged = totalEvents++;
    public static final int fileLoadProgressChanged = totalEvents++;
    public static final int fileLoaded = totalEvents++;
    public static final int fileLoadFailed = totalEvents++;
    public static final int filePreparingStarted = totalEvents++;
    public static final int fileNewChunkAvailable = totalEvents++;
    public static final int filePreparingFailed = totalEvents++;
    public static final int dialogsUnreadCounterChanged = totalEvents++;
    public static final int messagePlayingProgressDidChanged = totalEvents++;
    public static final int messagePlayingDidReset = totalEvents++;
    public static final int messagePlayingPlayStateChanged = totalEvents++;
    public static final int messagePlayingDidStart = totalEvents++;
    public static final int messagePlayingDidSeek = totalEvents++;
    public static final int messagePlayingGoingToStop = totalEvents++;
    public static final int recordProgressChanged = totalEvents++;
    public static final int recordStarted = totalEvents++;
    public static final int recordStartError = totalEvents++;
    public static final int recordStopped = totalEvents++;
    public static final int recordPaused = totalEvents++;
    public static final int recordResumed = totalEvents++;
    public static final int screenshotTook = totalEvents++;
    public static final int audioDidSent = totalEvents++;
    public static final int audioRecordTooShort = totalEvents++;
    public static final int audioRouteChanged = totalEvents++;
    public static final int didStartedCall = totalEvents++;
    public static final int groupCallUpdated = totalEvents++;
    public static final int storyGroupCallUpdated = totalEvents++;
    public static final int groupCallSpeakingUsersUpdated = totalEvents++;
    public static final int groupCallScreencastStateChanged = totalEvents++;
    public static final int activeGroupCallsUpdated = totalEvents++;
    public static final int applyGroupCallVisibleParticipants = totalEvents++;
    public static final int groupCallTypingsUpdated = totalEvents++;
    public static final int didEndCall = totalEvents++;
    public static final int closeInCallActivity = totalEvents++;
    public static final int groupCallVisibilityChanged = totalEvents++;
    public static final int liveStoryUpdated = totalEvents++;
    public static final int liveStoryMessageUpdate = totalEvents++;
    public static final int appDidLogout = totalEvents++;
    public static final int configLoaded = totalEvents++;
    public static final int needDeleteDialog = totalEvents++;
    public static final int newEmojiSuggestionsAvailable = totalEvents++;
    public static final int themeUploadedToServer = totalEvents++;
    public static final int themeUploadError = totalEvents++;
    public static final int dialogFiltersUpdated = totalEvents++;
    public static final int dialogFiltersUnreadOnlyChanged = totalEvents++;
    public static final int dialogsReadKeptReleased = totalEvents++;
    public static final int filterSettingsUpdated = totalEvents++;
    public static final int suggestedFiltersLoaded = totalEvents++;
    public static final int updateBotMenuButton = totalEvents++;
    public static final int giftsToUserSent = totalEvents++;
    public static final int didStartedMultiGiftsSelector = totalEvents++;
    public static final int boostedChannelByUser = totalEvents++;
    public static final int boostByChannelCreated = totalEvents++;
    public static final int didUpdatePremiumGiftStickers = totalEvents++;
    public static final int didUpdateTonGiftStickers = totalEvents++;
    public static final int didUpdatePremiumGiftFieldIcon = totalEvents++;
    public static final int storiesEnabledUpdate = totalEvents++;
    public static final int storiesBlocklistUpdate = totalEvents++;
    public static final int storiesLimitUpdate = totalEvents++;
    public static final int storiesSendAsUpdate = totalEvents++;
    public static final int unconfirmedAuthUpdate = totalEvents++;
    public static final int simBindStateChanged = totalEvents++;
    public static final int simBindUnfrozen = totalEvents++;
    public static final int simBindSuggest = totalEvents++;
    public static final int dialogPhotosUpdate = totalEvents++;
    public static final int channelRecommendationsLoaded = totalEvents++;
    public static final int savedMessagesDialogsUpdate = totalEvents++;
    public static final int savedReactionTagsUpdate = totalEvents++;
    public static final int userIsPremiumBlockedUpadted = totalEvents++;
    public static final int storyAlbumsCollectionsUpdate = totalEvents++;
    public static final int savedMessagesForwarded = totalEvents++;
    public static final int emojiKeywordsLoaded = totalEvents++;
    public static final int smsJobStatusUpdate = totalEvents++;
    public static final int storyQualityUpdate = totalEvents++;
    public static final int openBoostForUsersDialog = totalEvents++;
    public static final int groupRestrictionsUnlockedByBoosts = totalEvents++;
    public static final int chatWasBoostedByUser = totalEvents++;
    public static final int groupPackUpdated = totalEvents++;
    public static final int timezonesUpdated = totalEvents++;
    public static final int customStickerCreated = totalEvents++;
    public static final int premiumFloodWaitReceived = totalEvents++;
    public static final int availableEffectsUpdate = totalEvents++;
    public static final int starOptionsLoaded = totalEvents++;
    public static final int starGiftOptionsLoaded = totalEvents++;
    public static final int starGiveawayOptionsLoaded = totalEvents++;
    public static final int starBalanceUpdated = totalEvents++;
    public static final int starTransactionsLoaded = totalEvents++;
    public static final int starSubscriptionsLoaded = totalEvents++;
    public static final int factCheckLoaded = totalEvents++;
    public static final int botStarsUpdated = totalEvents++;
    public static final int botStarsTransactionsLoaded = totalEvents++;
    public static final int channelStarsUpdated = totalEvents++;
    public static final int updateAllMessages = totalEvents++;
    public static final int starGiftsLoaded = totalEvents++;
    public static final int starUserGiftsLoaded = totalEvents++;
    public static final int starUserGiftCollectionsLoaded = totalEvents++;
    public static final int starGiftSoldOut = totalEvents++;
    public static final int onchainOfferBusyChanged = totalEvents++;
    public static final int updateStories = totalEvents++;
    public static final int botDownloadsUpdate = totalEvents++;
    public static final int channelSuggestedBotsUpdate = totalEvents++;
    public static final int channelConnectedBotsUpdate = totalEvents++;
    public static final int adminedChannelsLoaded = totalEvents++;
    public static final int messagesFeeUpdated = totalEvents++;
    public static final int commonChatsLoaded = totalEvents++;
    public static final int appConfigUpdated = totalEvents++;
    public static final int activeAuctionsUpdated = totalEvents++;
    public static final int conferenceEmojiUpdated = totalEvents++;
    public static final int contentSettingsLoaded = totalEvents++;
    public static final int musicListLoaded = totalEvents++;
    public static final int musicIdsLoaded = totalEvents++;
    public static final int profileMusicUpdated = totalEvents++;
    public static final int updatedChatRanks = totalEvents++;
    public static final int joinedGroup = totalEvents++;
    public static final int loadedAiComposeTones = totalEvents++;
    public static final int agentSettingsUpdated = totalEvents++;
    public static final int updatedChatbot = totalEvents++;
    public static final int walletUpdate = totalEvents++;
    public static final int walletTransactionsUpdate = totalEvents++;
    public static final int walletStakingUpdate = totalEvents++;

    public static final int activeAccountChanged = totalEvents++;
    public static final int pushMessagesUpdated = totalEvents++;
    public static final int wallpapersDidLoad = totalEvents++;
    public static final int wallpapersNeedReload = totalEvents++;
    public static final int didReceiveSmsCode = totalEvents++;
    public static final int didReceiveCall = totalEvents++;
    public static final int emojiLoaded = totalEvents++;
    public static final int invalidateMotionBackground = totalEvents++;
    public static final int closeOtherAppActivities = totalEvents++;
    public static final int cameraInitied = totalEvents++;
    public static final int didReplacedPhotoInMemCache = totalEvents++;
    public static final int didSetNewTheme = totalEvents++;
    public static final int themeListUpdated = totalEvents++;
    public static final int didApplyNewTheme = totalEvents++;
    public static final int themeAccentListUpdated = totalEvents++;
    public static final int needCheckSystemBarColors = totalEvents++;
    public static final int needShareTheme = totalEvents++;
    public static final int needSetDayNightTheme = totalEvents++;
    public static final int goingToPreviewTheme = totalEvents++;
    public static final int locationPermissionGranted = totalEvents++;
    public static final int locationPermissionDenied = totalEvents++;
    public static final int reloadInterface = totalEvents++;
    public static final int suggestedLangpack = totalEvents++;
    public static final int didSetNewWallpapper = totalEvents++;
    public static final int proxySettingsChanged = totalEvents++;
    public static final int proxyCheckDone = totalEvents++;
    public static final int proxyChangedByRotation = totalEvents++;
    public static final int liveLocationsChanged = totalEvents++;
    public static final int newLocationAvailable = totalEvents++;
    public static final int liveLocationsCacheChanged = totalEvents++;
    public static final int notificationsCountUpdated = totalEvents++;
    public static final int playerDidStartPlaying = totalEvents++;
    public static final int closeSearchByActiveAction = totalEvents++;
    public static final int messagePlayingSpeedChanged = totalEvents++;
    public static final int screenStateChanged = totalEvents++;
    public static final int didClearDatabase = totalEvents++;
    public static final int voipServiceCreated = totalEvents++;
    public static final int webRtcMicAmplitudeEvent = totalEvents++;
    public static final int webRtcSpeakerAmplitudeEvent = totalEvents++;
    public static final int showBulletin = totalEvents++;
    public static final int appUpdateAvailable = totalEvents++;
    public static final int appUpdateLoading = totalEvents++;
    public static final int onDatabaseMigration = totalEvents++;
    public static final int onEmojiInteractionsReceived = totalEvents++;
    public static final int emojiPreviewThemesChanged = totalEvents++;
    public static final int reactionsDidLoad = totalEvents++;
    public static final int attachMenuBotsDidLoad = totalEvents++;
    public static final int chatAvailableReactionsUpdated = totalEvents++;
    public static final int dialogsUnreadReactionsCounterChanged = totalEvents++;
    public static final int dialogsUnreadPollVotesCounterChanged = totalEvents++;
    public static final int onDatabaseOpened = totalEvents++;
    public static final int onDownloadingFilesChanged = totalEvents++;
    public static final int onActivityResultReceived = totalEvents++;
    public static final int onRequestPermissionResultReceived = totalEvents++;
    public static final int onUserRingtonesUpdated = totalEvents++;
    public static final int currentUserPremiumStatusChanged = totalEvents++;
    public static final int premiumPromoUpdated = totalEvents++;
    public static final int premiumStatusChangedGlobal = totalEvents++;
    public static final int currentUserShowLimitReachedDialog = totalEvents++;
    public static final int billingProductDetailsUpdated = totalEvents++;
    public static final int billingConfirmPurchaseError = totalEvents++;
    public static final int premiumStickersPreviewLoaded = totalEvents++;
    public static final int userEmojiStatusUpdated = totalEvents++;
    public static final int requestPermissions = totalEvents++;
    public static final int permissionsGranted = totalEvents++;
    public static final int activityPermissionsGranted = totalEvents++;
    public static final int topicsDidLoaded = totalEvents++;
    public static final int chatSwitchedForum = totalEvents++;
    public static final int didUpdateGlobalAutoDeleteTimer = totalEvents++;
    public static final int onDatabaseReset = totalEvents++;
    public static final int wallpaperSettedToUser = totalEvents++;
    public static final int storiesUpdated = totalEvents++;
    public static final int storyDeleted = totalEvents++;
    public static final int storiesListUpdated = totalEvents++;
    public static final int storiesDraftsUpdated = totalEvents++;
    public static final int chatlistFolderUpdate = totalEvents++;
    public static final int uploadStoryProgress = totalEvents++;
    public static final int uploadStoryEnd = totalEvents++;
    public static final int customTypefacesLoaded = totalEvents++;
    public static final int stealthModeChanged = totalEvents++;
    public static final int onReceivedChannelDifference = totalEvents++;
    public static final int storiesReadUpdated = totalEvents++;
    public static final int nearEarEvent = totalEvents++;
    public static final int translationModelDownloading = totalEvents++;
    public static final int translationModelDownloaded = totalEvents++;
    public static final int botForumTopicDidCreate = totalEvents++;
    public static final int botForumDraftUpdate = totalEvents++;
    public static final int botForumDraftDelete = totalEvents++;
    public static final int tlSchemeParseException = totalEvents++;
    public static final int memoryLeakFoundException = totalEvents++;
    public static final int callTabsVisibleToggled = totalEvents++;
    public static final int contactsPermissionBadgeCheck = totalEvents++;
    public static final int guardBotDecisionResult = totalEvents++;
    public static final int webBrowserSettingsUpdate = totalEvents++;
    public static final int communityPendingRequestsUpdate = totalEvents++;
    public static final int communitySwitchedCollapsed = totalEvents++;
    public static final int aiChatStyleUpdated = totalEvents++;

    public static final int cgUpdateSearchFiledVisibility = totalEvents++;

    public static final int cgTabsUpdated = totalEvents++;
    public static final int pluginsUpdated = totalEvents++;
    public static final int pluginMenuItemsUpdated = totalEvents++;
    public static final int customTitleUpdated = totalEvents++;
    public static final int pluginSettingsRegistered = totalEvents++;
    public static final int pluginSettingsUnregistered = totalEvents++;
    public static final int pluginIsNotResponding = totalEvents++;

    public static final int nmUpdateBubbleShape = totalEvents++;

    public static final int nmUpdateOnlineIndicator = totalEvents++;

    public static final int infoCardsLayoutChanged = totalEvents++;

    public static final int infoCardsSettingsChanged = totalEvents++;

    public static final int infoCardsColorModeChanged = totalEvents++;

    public static final int infoCardsActiveCardChanged = totalEvents++;
    public static final int messagePlayingMetadataChanged = totalEvents++;
    public static final int nimarkoBannerDisplayChanged = totalEvents++;
    public static final int nimarkoChatProtectionChanged = totalEvents++;
    public static final int peerColorsUpdated = totalEvents++;
    public static final int messageWaveformDidLoad = totalEvents++;
    public static final int reactionPreferencesUpdated = totalEvents++;

    public static final int feedNeedReload = totalEvents++;
    public static final int feedRowsChanged = totalEvents++;
    public static final int feedInitialNetworkWait = totalEvents++;
    public static final int profileDesignChanged = totalEvents++;
    public static final int feedChannelAccessChanged = totalEvents++;
    public static final int playbackCallStateChanged = totalEvents++;
    public static final int didApplyDayNightTheme = totalEvents++;
    public static final int folderPlacementChanged = totalEvents++;
    public static final int selectionReactionsSettingChanged = totalEvents++;

    public static boolean alreadyLogged;

    private final SparseArray<ArrayList<NotificationCenterDelegate>> observers = new SparseArray<>();
    private final SparseArray<ArrayList<NotificationCenterDelegate>> removeAfterBroadcast = new SparseArray<>();
    private final SparseArray<ArrayList<NotificationCenterDelegate>> addAfterBroadcast = new SparseArray<>();
    private final ArrayList<DelayedPost> delayedPosts = new ArrayList<>(10);
    private final ArrayList<Runnable> delayedRunnables  = new ArrayList<>(10);
    private final ArrayList<Runnable> delayedRunnablesTmp  = new ArrayList<>(10);
    private final ArrayList<DelayedPost> delayedPostsTmp = new ArrayList<>(10);
    private boolean drainingDelayed, delayedDrainRequested;
    private final ArrayList<PostponeNotificationCallback> postponeCallbackList = new ArrayList<>(10);

    private Runnable checkForExpiredNotifications;

    private int broadcasting = 0;

    private int animationInProgressCount;
    private int animationInProgressPointer = 1;

    HashSet<Integer> heavyOperationsCounter = new HashSet<>();

    private final SparseArray<AllowedNotifications> allowedNotifications = new SparseArray<>();

    public interface NotificationCenterDelegate {
        void didReceivedNotification(int id, int account, Object... args);
    }

    boolean hasDeferredNewMessageBatch(ArrayList<MessageObject> messages) {
        for (int i = delayedPosts.size() - 1; i >= 0; i--) {
            DelayedPost post = delayedPosts.get(i);
            if (post.animationBlocked && post.id == didReceiveNewMessages && post.args.length > 1 && post.args[1] == messages) return true;
        }
        return false;
    }

    private static class DelayedPost {

        private DelayedPost(int id, Object[] args) {
            this(id, args, false);
        }

        private DelayedPost(int id, Object[] args, boolean animationBlocked) {
            this.id = id;
            this.args = args;
            this.animationBlocked = animationBlocked;
        }

        private final boolean animationBlocked;
        private boolean superseded;
        private int id;
        private Object[] args;
    }

    private int currentAccount;
    private int currentHeavyOperationFlags;
    private static volatile NotificationCenter[] Instance = new NotificationCenter[UserConfig.MAX_ACCOUNT_COUNT];
    private static volatile NotificationCenter globalInstance;
    private static volatile NotificationCenter invalidAccountInstance;
    private static volatile boolean invalidAccountLogged;

    @UiThread
    public static NotificationCenter getInstance(int num) {
        if (num < 0 || num >= Instance.length) {
            if (!invalidAccountLogged) {
                invalidAccountLogged = true;
                FileLog.w("NotificationCenter: ignoring invalid account index " + num);
            }
            NotificationCenter sink = invalidAccountInstance;
            if (sink == null) {
                synchronized (NotificationCenter.class) {
                    sink = invalidAccountInstance;
                    if (sink == null) {
                        invalidAccountInstance = sink = new DiscardNotificationCenter();
                    }
                }
            }
            return sink;
        }
        NotificationCenter localInstance = Instance[num];
        if (localInstance == null) {
            synchronized (NotificationCenter.class) {
                localInstance = Instance[num];
                if (localInstance == null) {
                    Instance[num] = localInstance = new NotificationCenter(num);
                }
            }
        }
        return localInstance;
    }

    @UiThread
    public static NotificationCenter getGlobalInstance() {
        NotificationCenter localInstance = globalInstance;
        if (localInstance == null) {
            synchronized (NotificationCenter.class) {
                localInstance = globalInstance;
                if (localInstance == null) {
                    globalInstance = localInstance = new NotificationCenter(-1);
                }
            }
        }
        return localInstance;
    }

    public NotificationCenter(int account) {
        currentAccount = account;
    }

    private static final class DiscardNotificationCenter extends NotificationCenter {
        private static final Runnable EMPTY_LISTENER = () -> {};
        private static final ObserversGroup EMPTY_GROUP = new ObserversGroup() {
            @Override
            public ObserversGroup add(int id) {
                return this;
            }

            @Override
            public ObserversGroup addGlobal(int id) {
                return this;
            }

            @Override
            public void removeAllObservers() {}
        };

        private DiscardNotificationCenter() {
            super(-2);
        }

        @Override
        public void addObserver(NotificationCenterDelegate observer, int id) {}

        @Override
        public void addWeakObserver(NotificationCenterDelegate observer, int id) {}

        @Override
        public void removeObserver(NotificationCenterDelegate observer, int id) {}

        @Override
        public void postNotificationName(int id, Object... args) {}

        @Override
        public void postNotificationNameOnUIThread(int id, Object... args) {}

        @Override
        public void postNotificationNameInternal(int id, boolean allowDuringAnimation, Object... args) {}

        @Override
        public int setAnimationInProgress(int oldIndex, int[] allowedNotifications, boolean stopHeavyOperations) {
            return 0;
        }

        @Override
        public ObserversGroup createObserversGroup(NotificationCenterDelegate delegate) {
            return EMPTY_GROUP;
        }

        @Override
        public ObserversGroup createWeakObserversGroup(NotificationCenterDelegate delegate) {
            return EMPTY_GROUP;
        }

        @Override
        public Runnable listen(View view, int id, Utilities.Callback<Object[]> callback) {
            return EMPTY_LISTENER;
        }

        @Override
        public void addPostponeNotificationsCallback(PostponeNotificationCallback callback) {}

        @Override
        public void removePostponeNotificationsCallback(PostponeNotificationCallback callback) {}
    }

    public int setAnimationInProgress(int oldIndex, int[] allowedNotifications) {
        return setAnimationInProgress(oldIndex, allowedNotifications, true);
    }

    public int setAnimationInProgress(int oldIndex, int[] allowedNotifications, boolean stopHeavyOperations) {
        onAnimationFinish(oldIndex);
        if (heavyOperationsCounter.isEmpty() && stopHeavyOperations) {
            getGlobalInstance().postNotificationName(stopAllHeavyOperations, 512);
        }

        animationInProgressCount++;
        animationInProgressPointer++;

        if (stopHeavyOperations) {
            heavyOperationsCounter.add(animationInProgressPointer);
        }
        AllowedNotifications notifications = new AllowedNotifications();
        notifications.allowedIds = allowedNotifications;
        this.allowedNotifications.put(animationInProgressPointer, notifications);
        if (checkForExpiredNotifications == null) {
            AndroidUtilities.runOnUIThread(checkForExpiredNotifications = this::checkForExpiredNotifications, EXPIRE_NOTIFICATIONS_TIME);
        }

        return animationInProgressPointer;
    }

    private void checkForExpiredNotifications() {
        checkForExpiredNotifications = null;
        if (this.allowedNotifications.size() == 0) {
            return;
        }
        long currentTime = SystemClock.elapsedRealtime();
        ArrayList<Integer> expiredIndices = null;
        for (int i = 0; i < allowedNotifications.size(); i++) {
            AllowedNotifications allowedNotification = allowedNotifications.valueAt(i);
            if (currentTime - allowedNotification.time >= EXPIRE_NOTIFICATIONS_TIME) {
                if (expiredIndices == null) {
                    expiredIndices = new ArrayList<>();
                }
                expiredIndices.add(allowedNotifications.keyAt(i));
            }
        }
        if (expiredIndices != null) {
            for (int i = 0; i < expiredIndices.size(); i++) {
                onAnimationFinish(expiredIndices.get(i));
            }
        }
        if (allowedNotifications.size() != 0) {
            long oldest = Long.MAX_VALUE;
            for (int i = 0; i < allowedNotifications.size(); i++) {
                oldest = Math.min(oldest, allowedNotifications.valueAt(i).time);
            }
            if (checkForExpiredNotifications != null) {
                AndroidUtilities.cancelRunOnUIThread(checkForExpiredNotifications);
            }
            long delay = Math.max(1, oldest + EXPIRE_NOTIFICATIONS_TIME - SystemClock.elapsedRealtime());
            AndroidUtilities.runOnUIThread(checkForExpiredNotifications = this::checkForExpiredNotifications, delay);
        }
    }

    public void updateAllowedNotifications(int transitionAnimationIndex, int[] allowedNotifications) {
        AllowedNotifications notifications = this.allowedNotifications.get(transitionAnimationIndex);
        if (notifications != null) {
            notifications.allowedIds = allowedNotifications;
        }
    }

    public void onAnimationFinish(int index) {
        AllowedNotifications allowed = allowedNotifications.get(index);
        allowedNotifications.delete(index);
        if (allowed != null) {
            animationInProgressCount--;
            if (!heavyOperationsCounter.isEmpty()) {
                heavyOperationsCounter.remove(index);
                if (heavyOperationsCounter.isEmpty()) {
                    NotificationCenter.getGlobalInstance().postNotificationName(startAllHeavyOperations, 512);
                }
            }
            if (animationInProgressCount == 0) {
                runDelayedNotifications();
            }
        }
        if (checkForExpiredNotifications != null && allowedNotifications.size() == 0) {
            AndroidUtilities.cancelRunOnUIThread(checkForExpiredNotifications);
            checkForExpiredNotifications = null;
        }
    }

    public void runDelayedNotifications() {
        if (isAnimationInProgress()) {
            return;
        }
        if (drainingDelayed) {
            delayedDrainRequested = true;
            return;
        }
        drainingDelayed = true;
        try {
            if (!delayedPosts.isEmpty()) {
                delayedPostsTmp.addAll(delayedPosts);
                delayedPosts.clear();
                int next = 0;
                try {
                    while (next < delayedPostsTmp.size() && !isAnimationInProgress()) {
                        DelayedPost post = delayedPostsTmp.get(next++);
                        if (!post.superseded) postNotificationNameInternal(post.id, true, post.args);
                    }
                } finally {
                    if (next < delayedPostsTmp.size()) {
                        delayedPosts.addAll(0, delayedPostsTmp.subList(next, delayedPostsTmp.size()));
                    }
                    delayedPostsTmp.clear();
                }
            }
            if (!isAnimationInProgress() && !(delayedDrainRequested && !delayedPosts.isEmpty())
                    && !delayedRunnables.isEmpty()) {
                delayedRunnablesTmp.addAll(delayedRunnables);
                delayedRunnables.clear();
                for (int a = 0; a < delayedRunnablesTmp.size(); a++) {
                    AndroidUtilities.runOnUIThread(delayedRunnablesTmp.get(a));
                }
                delayedRunnablesTmp.clear();
            }
        } finally {
            drainingDelayed = false;
            if (delayedDrainRequested) {
                delayedDrainRequested = false;
                if (!isAnimationInProgress() && (!delayedPosts.isEmpty() || !delayedRunnables.isEmpty())) {
                    AndroidUtilities.runOnUIThread(this::runDelayedNotifications);
                }
            }
        }
    }

    public boolean isAnimationInProgress() {
        return animationInProgressCount > 0;
    }

    public int getCurrentHeavyOperationFlags() {
        return currentHeavyOperationFlags;
    }

    public ArrayList<NotificationCenterDelegate> getObservers(int id) {
        final ArrayList<NotificationCenterDelegate> objects = observers.get(id);
        if (objects == null) {
            return null;
        }
        final ArrayList<NotificationCenterDelegate> result = new ArrayList<>(objects.size());
        for (int a = 0; a < objects.size(); a++) {
            final NotificationCenterDelegate delegate = unwrap(objects.get(a));
            if (delegate != null) {
                result.add(delegate);
            }
        }
        return result;
    }

    public void postNotificationNameOnUIThread(final int id, final Object... args) {
        AndroidUtilities.runOnUIThread(() -> postNotificationName(id, args));
    }

    private static Object[] notificationArgs(int id, Object[] supplied) {
        if (id != updateInterfaces) return supplied;
        if (supplied == null || supplied.length == 0) return null;
        if (supplied[0] instanceof Integer) return supplied;
        if (!(supplied[0] instanceof Long)) return null;
        long mask = (Long) supplied[0];
        if (mask < Integer.MIN_VALUE || mask > 0xffffffffL) return null;
        Object[] copy = supplied.clone();
        copy[0] = (int) mask;
        return copy;
    }

    public void postNotificationName(final int id, Object... supplied) {
        Object[] args = notificationArgs(id, supplied);
        if (id == updateInterfaces && args == null) return;
        boolean readInterfaceUpdate = false;
        if (id == updateInterfaces
                && (isAnimationInProgress() || BuildVars.DEBUG_VERSION)
                && args.length > 0
                && args[0] instanceof Integer) {
            int mask = (Integer) args[0];
            int readMask = mask & MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE;
            int deferredMask = mask & ~MessagesController.UPDATE_MASK_READ_DIALOG_MESSAGE;
            if (readMask != 0 && deferredMask != 0) {
                Object[] readArgs = args.clone();
                readArgs[0] = readMask;
                postNotificationNameInternal(id, true, readArgs);

                args = args.clone();
                args[0] = deferredMask;
            } else {
                readInterfaceUpdate = readMask != 0;
            }
        }
        boolean manualThemeSwitch = id == needSetDayNightTheme && args.length >= 4
                && Boolean.FALSE.equals(args[1]) && args[2] instanceof int[];
        if (manualThemeSwitch) {
            for (int i = delayedPosts.size() - 1; i >= 0; --i) {
                if (delayedPosts.get(i).id == needSetDayNightTheme) delayedPosts.remove(i);
            }
            for (DelayedPost pending : delayedPostsTmp) {
                if (pending.id == needSetDayNightTheme) pending.superseded = true;
            }
        }
        boolean allowDuringAnimation = manualThemeSwitch || readInterfaceUpdate || id == startAllHeavyOperations || id == stopAllHeavyOperations || id == didReplacedPhotoInMemCache || id == closeChats || id == invalidateMotionBackground || id == needCheckSystemBarColors || id == messageReceivedByServer2;
        ArrayList<Integer> expiredIndices = null;
        if (!allowDuringAnimation && allowedNotifications.size() > 0) {
            int size = allowedNotifications.size();
            int allowedCount = 0;
            long currentTime = SystemClock.elapsedRealtime();
            for (int i = 0; i < allowedNotifications.size(); i++) {
                AllowedNotifications allowedNotification = allowedNotifications.valueAt(i);
                if (currentTime - allowedNotification.time >= EXPIRE_NOTIFICATIONS_TIME) {
                    if (expiredIndices == null) {
                        expiredIndices = new ArrayList<>();
                    }
                    expiredIndices.add(allowedNotifications.keyAt(i));
                }
                int[] allowed = allowedNotification.allowedIds;
                if (allowed != null) {
                    for (int a = 0; a < allowed.length; a++) {
                        if (allowed[a] == id) {
                            allowedCount++;
                            break;
                        }
                    }
                } else {
                    break;
                }
            }
            allowDuringAnimation = size == allowedCount;
        }
        if (id == startAllHeavyOperations) {
            Integer flags = (Integer) args[0];
            currentHeavyOperationFlags &= ~flags;
        } else if (id == stopAllHeavyOperations) {
            Integer flags = (Integer) args[0];
            currentHeavyOperationFlags |= flags;
        }
        if (!readInterfaceUpdate && shouldDebounce(id, args) && BuildVars.DEBUG_VERSION) {
            postNotificationDebounced(id, args);
        } else {
            postNotificationNameInternal(id, allowDuringAnimation, args);
        }

        if (expiredIndices != null) {
            for (int i = 0; i < expiredIndices.size(); i++) {
                onAnimationFinish(expiredIndices.get(i));
            }
        }
    }

    SparseArray<Runnable> alreadyPostedRunnubles = new SparseArray<>();

    private void postNotificationDebounced(int id, Object[] args) {
        int hash = id + (Arrays.hashCode(args) << 16);
        if (alreadyPostedRunnubles.indexOfKey(hash) >= 0) {

            return;
        }
        final Runnable runnable = () -> {
            postNotificationNameInternal(id, false, args);
            alreadyPostedRunnubles.remove(hash);
        };
        alreadyPostedRunnubles.put(hash, runnable);
        AndroidUtilities.runOnUIThread(runnable, 250);
    }

    private boolean shouldDebounce(int id, Object[] args) {
        return id == updateInterfaces;
    }

    @UiThread
    public void postNotificationNameInternal(int id, boolean allowDuringAnimation, Object... supplied) {
        final Object[] args = notificationArgs(id, supplied);
        if (id == updateInterfaces && args == null) return;
        if (BuildVars.DEBUG_VERSION) {
            if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
                throw new RuntimeException("postNotificationName allowed only from MAIN thread");
            }
        }
        if (!allowDuringAnimation && isAnimationInProgress()) {
            if (id == needSetDayNightTheme && args.length == 4 && args[2] == null) {
                for (int i = delayedPosts.size() - 1; i >= 0; i--) {
                    DelayedPost previous = delayedPosts.get(i);
                    if (previous.id == id && previous.args.length == 4 && previous.args[2] == null) {
                        delayedPosts.remove(i);
                    }
                }
            }
            DelayedPost delayedPost = new DelayedPost(id, args, true);
            delayedPosts.add(delayedPost);
            return;
        }
        if (!postponeCallbackList.isEmpty()) {
            for (int i = 0; i < postponeCallbackList.size(); i++) {
                PostponeNotificationCallback callback = postponeCallbackList.get(i);
                boolean postpone;
                long token = RawProxyDiagnostics.begin(callback, RawProxyDiagnostics.Phase.POSTPONE_DELIVERY);
                try {
                    postpone = callback.needPostpone(id, currentAccount, args);
                } catch (RuntimeException | Error failure) {
                    RawProxyDiagnostics.failure(token, failure);
                    if (!RawProxyDiagnostics.isUnimplementedCallback(callback, failure)) throw failure;
                    postpone = false;
                } finally {
                    RawProxyDiagnostics.end(token);
                }
                if (postpone) {
                    delayedPosts.add(new DelayedPost(id, args));
                    return;
                }
            }
        }
        Throwable deliveryFailure = null;
        broadcasting++;
        try {
            ArrayList<NotificationCenterDelegate> objects = observers.get(id);
            if (objects != null && !objects.isEmpty()) {
                for (int a = 0; a < objects.size(); a++) {
                    NotificationCenterDelegate obj = objects.get(a);
                    deliverNotification(obj, id, currentAccount, args);
                }
            }
        } catch (RuntimeException | Error failure) {
            deliveryFailure = failure;
            throw failure;
        } finally {
            broadcasting--;
            if (broadcasting == 0) {
                if (deliveryFailure == null) {
                    drainPendingObservers();
                } else {
                    try {
                        drainPendingObservers();
                    } catch (RuntimeException | Error cleanupFailure) {
                        if (cleanupFailure != deliveryFailure) {
                            deliveryFailure.addSuppressed(cleanupFailure);
                        }
                    }
                }
            }
        }
    }

    private void drainPendingObservers() {
        if (removeAfterBroadcast.size() != 0) {
            for (int a = 0; a < removeAfterBroadcast.size(); a++) {
                int key = removeAfterBroadcast.keyAt(a);
                ArrayList<NotificationCenterDelegate> arrayList = removeAfterBroadcast.get(key);
                for (int b = 0; b < arrayList.size(); b++) {
                    NotificationCenterDelegate observer = arrayList.get(b);
                    long token = RawProxyDiagnostics.begin(diagnosticObserver(observer), RawProxyDiagnostics.Phase.DRAIN_REMOVE);
                    try {
                        removeObserver(observer, key);
                    } catch (RuntimeException | Error failure) {
                        RawProxyDiagnostics.failure(token, failure);
                        throw failure;
                    } finally {
                        RawProxyDiagnostics.end(token);
                    }
                }
            }
            removeAfterBroadcast.clear();
        }
        if (addAfterBroadcast.size() != 0) {
            for (int a = 0; a < addAfterBroadcast.size(); a++) {
                int key = addAfterBroadcast.keyAt(a);
                ArrayList<NotificationCenterDelegate> arrayList = addAfterBroadcast.get(key);
                for (int b = 0; b < arrayList.size(); b++) {
                    addObserverInternal(arrayList.get(b), key, true);
                }
            }
            addAfterBroadcast.clear();
        }
    }

    private static void deliverNotification(NotificationCenterDelegate observer, int id, int account, Object[] args) {
        long token = RawProxyDiagnostics.begin(observer, RawProxyDiagnostics.Phase.DELIVERY);
        try {
            observer.didReceivedNotification(id, account, args);
        } catch (RuntimeException | Error failure) {
            RawProxyDiagnostics.failure(token, failure);
            if (!RawProxyDiagnostics.isUnimplementedCallback(observer, failure)) throw failure;
        } finally {
            RawProxyDiagnostics.end(token);
        }
    }

    private static NotificationCenterDelegate diagnosticObserver(NotificationCenterDelegate observer) {
        return observer instanceof WeakObserversGroupImpl
                ? ((WeakObserversGroupImpl) observer).reference.get() : observer;
    }

    public void updateObserver(boolean add, NotificationCenterDelegate observer, int id) {
        if (add) {
            addObserver(observer, id);
        } else {
            removeObserver(observer, id);
        }
    }

    public interface ObserversGroup {
        ObserversGroup add(int id);
        ObserversGroup addGlobal(int id);
        void removeAllObservers();
    }

    private static final class ObserversGroupImpl implements ObserversGroup {
        private NotificationCenter notificationCenter;
        private NotificationCenterDelegate delegate;
        private final MutableIntList ids = new MutableIntList();
        private ObserversGroupImpl globalGroup;

        private ObserversGroupImpl(NotificationCenter center, NotificationCenterDelegate delegate) {
            this.notificationCenter = center;
            this.delegate = delegate;
        }

        @Override
        public ObserversGroup add(int id) {
            if (delegate == null) {
                return this;
            }

            ids.add(id);
            notificationCenter.addObserverInternal(delegate, id);
            return this;
        }

        @Override
        public ObserversGroup addGlobal(int id) {
            if (delegate == null) {
                return this;
            }

            if (globalGroup == null) {
                globalGroup = new ObserversGroupImpl(getGlobalInstance(), delegate);
            }

            globalGroup.add(id);
            return this;
        }

        @Override
        public void removeAllObservers() {
            if (delegate == null) {
                return;
            }

            if (globalGroup != null) {
                globalGroup.removeAllObservers();
                globalGroup = null;
            }

            for (int a = 0, N = ids.getSize(); a < N; a++) {
                notificationCenter.removeObserver(delegate, ids.get(a));
            }
            ids.clear();
            notificationCenter = null;
            delegate = null;
        }
    }

    private static final class WeakObserversGroupImpl implements ObserversGroup, NotificationCenterDelegate {
        private final ObserversGroupImpl observersGroup;
        private final WeakReference<NotificationCenterDelegate> reference;

        private WeakObserversGroupImpl(NotificationCenter center, NotificationCenterDelegate delegate) {
            observersGroup = new ObserversGroupImpl(center, this);
            reference = new WeakReference<>(delegate);
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            final NotificationCenterDelegate delegate = reference.get();
            if (delegate != null) {
                deliverNotification(delegate, id, account, args);
            } else {
                FileLog.e("MEMORY_LEAK observer " + id + " with destroyed WeakReference");
                removeAllObservers();
            }
        }

        @Override
        public ObserversGroup add(int id) {
            return observersGroup.add(id);
        }

        @Override
        public ObserversGroup addGlobal(int id) {
            return observersGroup.addGlobal(id);
        }

        @Override
        public void removeAllObservers() {
            observersGroup.removeAllObservers();
        }
    }

    public ObserversGroup createObserversGroup(NotificationCenterDelegate delegate) {
        return new ObserversGroupImpl(this, delegate);
    }

    public ObserversGroup createWeakObserversGroup(NotificationCenterDelegate delegate) {
        return new WeakObserversGroupImpl(this, delegate);
    }

    @Deprecated(since = "use createWeakObserversGroup or createObserversGroup")
    public void addObserver(NotificationCenterDelegate observer, int id) {
        addObserverInternal(observer, id);
    }

    public void addWeakObserver(NotificationCenterDelegate observer, int id) {
        if (observer == null) {
            return;
        }
        addObserverInternal(new WeakDelegate(this, observer), id);
    }

    private static final class WeakDelegate implements NotificationCenterDelegate {
        private final NotificationCenter center;
        private final WeakReference<NotificationCenterDelegate> reference;
        private final int hash;

        private WeakDelegate(NotificationCenter center, NotificationCenterDelegate delegate) {
            this.center = center;
            this.reference = new WeakReference<>(delegate);
            this.hash = System.identityHashCode(delegate);
        }

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            final NotificationCenterDelegate delegate = reference.get();
            if (delegate != null) {
                deliverNotification(delegate, id, account, args);
            } else {
                center.removeObserverInternal(this, id);
            }
        }

        @Override
        public boolean equals(@Nullable Object o) {
            if (this == o) return true;
            if (!(o instanceof WeakDelegate)) return false;
            final NotificationCenterDelegate delegate = reference.get();
            return delegate != null && delegate == ((WeakDelegate) o).reference.get();
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private static NotificationCenterDelegate unwrap(NotificationCenterDelegate delegate) {
        return delegate instanceof WeakDelegate ? ((WeakDelegate) delegate).reference.get() : delegate;
    }

    private static boolean containsObserver(ArrayList<NotificationCenterDelegate> objects, NotificationCenterDelegate observer) {
        final NotificationCenterDelegate target = unwrap(observer);
        if (target == null) {
            return false;
        }
        if (objects instanceof UniqArrayList) {
            return objects.contains(target) || objects.contains(new WeakDelegate(null, target));
        }
        for (int a = 0, N = objects.size(); a < N; a++) {
            final NotificationCenterDelegate o = objects.get(a);
            if (target.equals(o) || o instanceof WeakDelegate && ((WeakDelegate) o).reference.get() == target) {
                return true;
            }
        }
        return false;
    }

    private void addObserverInternal(NotificationCenterDelegate observer, int id) {
        addObserverInternal(observer, id, false);
    }

    private void addObserverInternal(NotificationCenterDelegate observer, int id, boolean draining) {
        if (BuildVars.DEBUG_VERSION) {
            if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
                throw new RuntimeException("addObserver allowed only from MAIN thread");
            }
        }
        long token = RawProxyDiagnostics.begin(diagnosticObserver(observer), broadcasting != 0
                ? RawProxyDiagnostics.Phase.DEFER_ADD
                : draining ? RawProxyDiagnostics.Phase.DRAIN_ADD : RawProxyDiagnostics.Phase.ADD);
        try {
            if (broadcasting != 0) {
                ArrayList<NotificationCenterDelegate> arrayList = addAfterBroadcast.get(id);
                if (arrayList == null) {
                    arrayList = new ArrayList<>();
                    addAfterBroadcast.put(id, arrayList);
                }
                arrayList.add(observer);
                return;
            }
            ArrayList<NotificationCenterDelegate> objects = observers.get(id);
            if (objects == null) {
                observers.put(id, (objects = createArrayForId(id)));
            }
            if (containsObserver(objects, observer)) {
                return;
            }
            objects.add(observer);
            if (BuildVars.DEBUG_VERSION && !alreadyLogged) {
                if (objects.size() > 1000) {
                    alreadyLogged = true;
                    FileLog.e(new RuntimeException("Total observers more than 1000, need check for memory leak. " + id), true);
                }
            }
        } catch (RuntimeException | Error failure) {
            RawProxyDiagnostics.failure(token, failure);
            throw failure;
        } finally {
            RawProxyDiagnostics.end(token);
        }
    }

    private ArrayList<NotificationCenterDelegate> createArrayForId(int id) {

        if (id == didReplacedPhotoInMemCache || id == stopAllHeavyOperations || id == startAllHeavyOperations) {
            return new UniqArrayList<>();
        }
        return new ArrayList<>();
    }

    public void removeObserver(NotificationCenterDelegate observer, int id) {
        removeObserverInternal(observer, id);
    }

    private void removeObserverInternal(NotificationCenterDelegate observer, int id) {
        if (BuildVars.DEBUG_VERSION) {
            if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
                throw new RuntimeException("removeObserver allowed only from MAIN thread");
            }
        }
        long token = RawProxyDiagnostics.begin(diagnosticObserver(observer), broadcasting != 0
                ? RawProxyDiagnostics.Phase.DEFER_REMOVE : RawProxyDiagnostics.Phase.REMOVE);
        try {
            if (broadcasting != 0) {
                ArrayList<NotificationCenterDelegate> pending = addAfterBroadcast.get(id);
                if (pending != null) {
                    removeMatchingObservers(pending, observer);
                }
                ArrayList<NotificationCenterDelegate> arrayList = removeAfterBroadcast.get(id);
                if (arrayList == null) {
                    arrayList = new ArrayList<>();
                    removeAfterBroadcast.put(id, arrayList);
                }
                arrayList.add(observer);
                return;
            }
            ArrayList<NotificationCenterDelegate> objects = observers.get(id);
            if (objects != null) {
                removeMatchingObservers(objects, observer);
            }
        } catch (RuntimeException | Error failure) {
            RawProxyDiagnostics.failure(token, failure);
            throw failure;
        } finally {
            RawProxyDiagnostics.end(token);
        }
    }

    private static void removeMatchingObservers(ArrayList<NotificationCenterDelegate> objects, NotificationCenterDelegate observer) {
        final NotificationCenterDelegate target = unwrap(observer);
        if (objects instanceof UniqArrayList) {
            objects.remove(observer);
            if (target != null) {
                objects.remove(target);
                objects.remove(new WeakDelegate(null, target));
            }
            return;
        }
        for (int a = objects.size() - 1; a >= 0; a--) {
            final NotificationCenterDelegate o = objects.get(a);
            if (observer.equals(o)) {
                objects.remove(a);
            } else if (o instanceof WeakDelegate) {
                final NotificationCenterDelegate referent = ((WeakDelegate) o).reference.get();
                if (referent == null || referent == target) {
                    objects.remove(a);
                }
            }
        }
    }

    private static boolean isLiveObserver(NotificationCenterDelegate observer) {
        if (observer instanceof WeakObserversGroupImpl) {
            return ((WeakObserversGroupImpl) observer).reference.get() != null;
        }
        return unwrap(observer) != null;
    }

    public boolean hasObservers(int id) {
        final ArrayList<NotificationCenterDelegate> objects = observers.get(id);
        if (objects != null) {
            for (int i = 0; i < objects.size(); i++) {
                if (isLiveObserver(objects.get(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    public void addPostponeNotificationsCallback(PostponeNotificationCallback callback) {
        if (BuildVars.DEBUG_VERSION) {
            if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
                throw new RuntimeException("PostponeNotificationsCallback allowed only from MAIN thread");
            }
        }
        long token = RawProxyDiagnostics.begin(callback, RawProxyDiagnostics.Phase.POSTPONE_ADD);
        try {
            if (!postponeCallbackList.contains(callback)) {
                postponeCallbackList.add(callback);
            }
        } catch (RuntimeException | Error failure) {
            RawProxyDiagnostics.failure(token, failure);
            throw failure;
        } finally {
            RawProxyDiagnostics.end(token);
        }
    }

    public void removePostponeNotificationsCallback(PostponeNotificationCallback callback) {
        if (BuildVars.DEBUG_VERSION) {
            if (Thread.currentThread() != ApplicationLoader.applicationHandler.getLooper().getThread()) {
                throw new RuntimeException("removePostponeNotificationsCallback allowed only from MAIN thread");
            }
        }
        boolean removed;
        long token = RawProxyDiagnostics.begin(callback, RawProxyDiagnostics.Phase.POSTPONE_REMOVE);
        try {
            removed = postponeCallbackList.remove(callback);
        } catch (RuntimeException | Error failure) {
            RawProxyDiagnostics.failure(token, failure);
            throw failure;
        } finally {
            RawProxyDiagnostics.end(token);
        }
        if (removed) {
            runDelayedNotifications();
        }
    }

    public interface PostponeNotificationCallback {
        boolean needPostpone(int id, int currentAccount, Object[] args);
    }

    public void doOnIdle(Runnable runnable) {
        if (isAnimationInProgress()) {
            delayedRunnables.add(runnable);
        } else {
            runnable.run();
        }
    }

    public void removeDelayed(Runnable runnable) {
        delayedRunnables.remove(runnable);
    }

    private static class AllowedNotifications {

        int[] allowedIds;
        final long time;

        private AllowedNotifications() {
            time = SystemClock.elapsedRealtime();
        }
    }

    public Runnable listen(View view, final int id, final Utilities.Callback<Object[]> callback) {
        if (view == null || callback == null) {
            return () -> {};
        }
        final NotificationCenterDelegate delegate = (_id, account, args) -> {
            if (_id == id) {
                callback.run(args);
            }
        };
        final var viewListener = new View.OnAttachStateChangeListener() {
            boolean cancelled;

            @Override
            public void onViewAttachedToWindow(View view) {
                if (!cancelled) {
                    addObserverInternal(delegate, id);
                }
            }
            @Override
            public void onViewDetachedFromWindow(View view) {
                removeObserver(delegate, id);
            }
        };
        view.addOnAttachStateChangeListener(viewListener);
        if (view.isAttachedToWindow()) {
            viewListener.onViewAttachedToWindow(view);
        }

        return () -> {
            if (viewListener.cancelled) return;
            viewListener.cancelled = true;
            view.removeOnAttachStateChangeListener(viewListener);
            removeObserver(delegate, id);
        };
    }

    public static void listenEmojiLoading(View view) {
        getGlobalInstance().listen(view, NotificationCenter.emojiLoaded, args -> view.invalidate());
    }

    private class UniqArrayList<T> extends ArrayList<T> {
        HashSet<T> set = new HashSet<>();

        @Override
        public boolean add(T t) {
            if (set.add(t)) {
                return super.add(t);
            }
            return false;
        }

        @Override
        public void add(int index, T element) {
            if (set.add(element)) {
                super.add(index, element);
            }
        }

        @Override
        public boolean addAll(@NonNull Collection<? extends T> c) {
            boolean modified = false;
            for (T t : c) {
                if (add(t)) {
                    modified = true;
                }
            }
            return modified;
        }

        @Override
        public boolean addAll(int index, @NonNull Collection<? extends T> c) {
            throw new UnsupportedOperationException();
        }

        @Override
        public T remove(int index) {
            T t = super.remove(index);
            if (t != null) {
                set.remove(t);
            }
            return t;
        }

        @Override
        public boolean remove(@Nullable Object o) {
            if (set.remove(o)) {
                return super.remove(o);
            }
            return false;
        }

        @Override
        public boolean removeAll(@NonNull Collection<?> c) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean contains(@Nullable Object o) {
            return set.contains(o);
        }

        @Override
        public void clear() {
            set.clear();
            super.clear();
        }
    }

    public static void sanitize() {
        sanitizeInternal(globalInstance);
        for (NotificationCenter notificationCenter : Instance) {
            sanitizeInternal(notificationCenter);
        }
    }

    private static void sanitizeInternal(NotificationCenter notificationCenter) {
        if (notificationCenter == null || notificationCenter.broadcasting != 0) {
            return;
        }

        int unknownObservers = 0;
        for (int i = 0; i < notificationCenter.observers.size(); i++) {
            final int observerId = notificationCenter.observers.keyAt(i);
            final ArrayList<NotificationCenterDelegate> list = notificationCenter.observers.valueAt(i);

            for (int N = list.size(), a = N - 1; a >= 0; a--) {
                final NotificationCenterDelegate delegate = list.get(a);
                if (delegate instanceof WeakDelegate || delegate instanceof WeakObserversGroupImpl) {
                    if (!isLiveObserver(delegate)) {
                        list.remove(a);
                    }
                    continue;
                }
                if (delegate instanceof BaseController) {
                    continue;
                }

                if (delegate instanceof Context) {
                    if (isContextDestroyed((Context) delegate)) {
                        FileLog.e("MEMORY_LEAK observer " + observerId + " with destroyed Context");
                        list.remove(a);
                    }
                } else if (delegate instanceof View) {
                    if (isContextDestroyed(((View) delegate).getContext())) {
                        FileLog.e("MEMORY_LEAK observer " + observerId + " with View with destroyed Context");
                        list.remove(a);
                    }
                } else if (delegate instanceof BaseFragment) {
                    if (((BaseFragment) delegate).isFinished) {
                        FileLog.e("MEMORY_LEAK observer " + observerId + " with destroyed BaseFragment");
                        list.remove(a);
                    }
                } else if (delegate instanceof BottomSheet) {
                    if (((BottomSheet) delegate).isDismissed()) {
                        FileLog.e("MEMORY_LEAK observer " + observerId + " with destroyed BottomSheet");
                        list.remove(a);
                    }
                } else if (delegate instanceof AttachSheetDialog) {
                    if (((AttachSheetDialog) delegate).isDismissed()) {
                        FileLog.e("MEMORY_LEAK observer " + observerId + " with destroyed AttachSheetDialog");
                        list.remove(a);
                    }
                } else {
                    unknownObservers++;
                }
            }
        }
        if (unknownObservers > 0) {

        }
    }

    private static boolean isContextDestroyed(Context context) {
        if (context == null) return false;
        if (context instanceof Activity) {
            final Activity activity = (Activity) context;
            return activity.isDestroyed();
        }
        if (context instanceof ContextWrapper) {
            final Context baseContext = ((ContextWrapper) context).getBaseContext();
            return isContextDestroyed(baseContext);
        }
        return false;
    }

    public int getObserversSize() {
        int totalSize = 0;
        for (int i = 0; i < observers.size(); i++) {
            ArrayList<NotificationCenterDelegate> list = observers.valueAt(i);
            if (list != null) {
                totalSize += list.size();
            }
        }
        return totalSize;
    }

    public SparseArray<Integer> dumpObservers() {
        SparseArray<Integer> dump = new SparseArray<>();
        for (int i = 0; i < observers.size(); i++) {
            int key = observers.keyAt(i);
            ArrayList<NotificationCenterDelegate> list = observers.valueAt(i);
            dump.put(key, list != null ? list.size() : 0);
        }
        return dump;
    }

    public static void diffObserverDumps(SparseArray<Integer> before, SparseArray<Integer> after) {

        for (int i = 0; i < before.size(); i++) {
            int key = before.keyAt(i);
            int sizeBefore = before.valueAt(i);
            int sizeAfter = after.get(key, -1);
            if (sizeAfter == -1) {
                Log.i("ObserverDiff", "key=" + key + " REMOVED (was " + sizeBefore + ")");
            } else if (sizeBefore != sizeAfter) {
                Log.i("ObserverDiff", "key=" + key + " CHANGED: " + sizeBefore + " -> " + sizeAfter);
            }
        }

        for (int i = 0; i < after.size(); i++) {
            int key = after.keyAt(i);
            if (before.get(key, -1) == -1) {
                Log.i("ObserverDiff", "key=" + key + " ADDED (size=" + after.valueAt(i) + ")");
            }
        }
    }
}
