

/* Modifications Copyright (C) 2026 Ettacent */


package app.nimarkogram.messenger.utils.chats;

import org.telegram.tlgen.*;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.collection.LongSparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.ChatRightsEditActivity;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.ShareAlert;
import org.telegram.ui.Components.TranslateAlert2;
import org.telegram.ui.Components.UndoView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;

import java.util.ArrayList;
import java.util.Collections;

import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.AppResourcesHelper;
import app.nimarkogram.messenger.preferences.helpers.PopupHelper;
import app.nimarkogram.messenger.security.AppBiometricPrompt;
import app.nimarkogram.messenger.ui.JsonBottomSheet;
import app.nimarkogram.messenger.utils.BiometricAccessGuard;
import app.nimarkogram.messenger.utils.ProfileActivityHelper;
import app.nimarkogram.messenger.utils.ResourcesUtils;

public final class ChatHelper2 {

    private ChatHelper2() {}

    public static void forwardWithPasscode(BaseFragment fragment, long targetDialogId, Runnable action) {
        if (action == null) return;
        boolean encrypted = DialogObject.isEncryptedDialog(targetDialogId);
        if (fragment == null) {
            if (!AppConfig.askBiometricsToOpenChat
                    && !AppConfig.askBiometricsToOpenSavedMessages
                    && !(AppConfig.askBiometricsToOpenEncrypted && encrypted)) {
                action.run();
            }
            return;
        }
        boolean gateChat = AppConfig.askBiometricsToOpenChat
                && BiometricAccessGuard.isChatLocked(fragment.getCurrentAccount(), targetDialogId);
        boolean gateSavedMessages = ChatsPasswordHelper.isSavedMessagesProtected(
                fragment.getCurrentAccount(), targetDialogId);
        boolean gateEnc = AppConfig.askBiometricsToOpenEncrypted && encrypted;
        if (!gateChat && !gateSavedMessages && !gateEnc) {
            action.run();
            return;
        }
        if (fragment.getParentActivity() == null) return;
        if (!AppBiometricPrompt.canAuthenticateConfigured()) return;
        final int account = fragment.getCurrentAccount();
        final long userId = !encrypted && targetDialogId > 0 ? targetDialogId : 0L;
        final long chatId = !encrypted && targetDialogId < 0 ? -targetDialogId : 0L;
        final int encId = encrypted ? DialogObject.getEncryptedChatId(targetDialogId) : 0;
        if (AppBiometricPrompt.isRecentlyVerified(account, userId, chatId, encId)) {
            action.run();
            return;
        }
        try {
            AppBiometricPrompt.promptForChat(fragment.getParentActivity(), account, userId, chatId, encId, () -> {
                AppBiometricPrompt.markVerified(account, userId, chatId, encId);
                action.run();
            }, null);
        } catch (Throwable t) {
            FileLog.e("Nimarko forwarding authentication prompt failed closed", t);
        }
    }

    public static String getActiveUsername(long userId) {
        TLGen_User user = MessagesController.getInstance(UserConfig.selectedAccount).getUser(userId);
        if (user == null) return "";
        String username = null;
        ArrayList<TLGen_Username> usernames = new ArrayList<>();
        if (user.usernames != null) {
            usernames.addAll(user.usernames);
        }
        if (!TextUtils.isEmpty(user.username)) {
            username = user.username;
        }
        if (TextUtils.isEmpty(username)) {
            for (int i = 0; i < usernames.size(); i++) {
                TLGen_Username u = usernames.get(i);
                if (u != null && u.active && !TextUtils.isEmpty(u.username)) {
                    username = u.username;
                    break;
                }
            }
        }
        return username == null ? "" : username;
    }

    public static long getCustomChatID() {
        return getCustomChatID(UserConfig.selectedAccount);
    }

    public static long getCustomChatID(int account) {
        long selfId = UserConfig.getInstance(account).getClientUserId();
        return AppConfig.getEffectiveSavedMessagesDialogId(account, selfId);
    }

    public static long getCustomChatID(long selfId) {
        return AppConfig.getEffectiveSavedMessagesDialogId(selfId);
    }

    public static void updateStickerSetCache(BaseFragment fragment, TLRPC.TL_messages_stickerSet stickerSet, boolean emoji, boolean isKeyboardVisible) {
        TLMethod_messages_getStickerSet req = new TLMethod_messages_getStickerSet();
        TLGen_InputStickerSet_inputStickerSetShortName input = new TLGen_InputStickerSet_inputStickerSetShortName();
        input.short_name = stickerSet.set.short_name;
        req.stickerset = input;

        fragment.getConnectionsManager().sendRequest(req, (res, err) -> AndroidUtilities.runOnUIThread(() -> {
            if (res instanceof TLRPC.TL_messages_stickerSet) {
                fragment.getMediaDataController().putStickerSet((TLRPC.TL_messages_stickerSet) res, true);
                if (fragment.getParentActivity() == null || fragment.getContext() == null) return;
            } else {
                BulletinFactory.of(fragment)
                        .createSimpleBulletin(
                                R.raw.error,
                                getString(emoji ? R.string.AddEmojiNotFound : R.string.AddStickersNotFound)
                        )
                        .show(true);
            }
        }));
    }

    public static void makeReplyButtonClick(ChatActivity chatActivity, MessageObject selectedObject, boolean noForwards) {
        if (chatActivity == null) return;
        if (noForwards || chatActivity.isInScheduleMode()) {
            createReplyAction(chatActivity, selectedObject);
            return;
        }
        switch (AppConfig.actionsBarLeftButton) {
            case AppConfig.ACTIONS_LEFT_REPLY:
                createReplyAction(chatActivity, selectedObject);
                break;
            case AppConfig.ACTIONS_LEFT_SAVE_MESSAGE:
                createSaveMessagesSelected(chatActivity);
                break;
            case AppConfig.ACTIONS_LEFT_DIRECT_SHARE:
                createShareAlertSelected(chatActivity);
                break;
            case AppConfig.ACTIONS_LEFT_FORWARD_WO_AUTHORSHIP:
                chatActivity.openForward(false, true, false);
                break;
        }
    }

    public static void makeReplyButtonLongClick(ChatActivity chatActivity, boolean noForwards, Theme.ResourcesProvider resourcesProvider) {
        if (chatActivity == null || chatActivity.getContext() == null) return;

        final ArrayList<String> labels = new ArrayList<>();
        final ArrayList<Integer> values = new ArrayList<>();

        labels.add(getString(R.string.Forward));
        values.add(AppConfig.ACTIONS_LEFT_FORWARD_WO_AUTHORSHIP);

        labels.add(getString(R.string.Reply));
        values.add(AppConfig.ACTIONS_LEFT_REPLY);

        labels.add(getString(R.string.NM_MI_SaveToSaved));
        values.add(AppConfig.ACTIONS_LEFT_SAVE_MESSAGE);

        labels.add(getString(R.string.DirectShare));
        values.add(AppConfig.ACTIONS_LEFT_DIRECT_SHARE);

        final int currentIndex = Math.max(0, values.indexOf(AppConfig.actionsBarLeftButton));

        PopupHelper.showSimpleAlert(chatActivity.getContext(), resourcesProvider,
                getString(R.string.NM_MS_LeftBottomButton),
                labels.toArray(new CharSequence[0]),
                currentIndex,
                i -> {
                    AppConfig.setActionsBarLeftButton(values.get(i));

                    if (chatActivity.getActionsButtonsLayout() == null
                            || chatActivity.getActionsButtonsLayout().getReplyButton() == null) {
                        return;
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        int[] location = new int[2];
                        chatActivity.getActionsButtonsLayout().getReplyButton().getLocationOnScreen(location);
                        float centerX = location[0] + chatActivity.getActionsButtonsLayout().getReplyButton().getWidth() / 2f;
                        float centerY = location[1] + chatActivity.getActionsButtonsLayout().getReplyButton().getHeight() / 2f;
                        LaunchActivity.makeRipple(centerX, centerY, 5);
                    }

                    chatActivity.getActionsButtonsLayout().updateReplyButtonUI(
                            AppResourcesHelper.getLeftActionButtonText(noForwards),
                            AppResourcesHelper.getLeftActionButtonDrawable(noForwards),
                            AppConfig.actionsBarLeftButton != AppConfig.ACTIONS_LEFT_REPLY
                    );
                    chatActivity.getActionsButtonsLayout().updateForwardButtonUI(
                            getString(R.string.Forward),
                            R.drawable.input_forward,
                            AppConfig.actionsBarLeftButton == AppConfig.ACTIONS_LEFT_REPLY
                    );
                });
    }

    public static void createReplyAction(ChatActivity chatActivity, MessageObject selectedObject) {
        if (chatActivity == null) return;
        if (selectedObject != null && selectedObject.messageOwner != null && selectedObject.messageOwner.noforwards) {
            return;
        }
        TLGen_Chat currentChat = chatActivity.getCurrentChat();
        if (selectedObject != null && currentChat != null
                && (ChatObject.isNotInChat(currentChat) && !ChatObject.isMonoForum(currentChat) && !chatActivity.isThreadChat()
                    || ChatObject.isChannel(currentChat) && !ChatObject.canPost(currentChat) && !currentChat.megagroup
                    || !ChatObject.canSendMessages(currentChat))) {
            MessageObject messageObject = selectedObject;
            if (messageObject.getGroupId() != 0) {
                MessageObject.GroupedMessages group = chatActivity.getGroup(messageObject.getGroupId());
                if (group != null) {
                    messageObject = group.captionMessage;
                }
            }
            chatActivity.setReplyingMessageObject(messageObject);
            Bundle args = new Bundle();
            args.putBoolean("onlySelect", true);
            args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_FORWARD);
            args.putBoolean("quote", true);
            args.putBoolean("reply_to", true);
            chatActivity.putReplyToArgs(args, selectedObject);
            args.putInt("messagesCount", 1);
            args.putBoolean("canSelectTopics", true);
            DialogsActivity fragment = new DialogsActivity(args);
            fragment.setDelegate(chatActivity);
            chatActivity.presentFragment(fragment);
        } else {
            chatActivity.showFieldPanelForReply(selectedObject);
        }
        chatActivity.clearSelectionMode();
    }

    public static void createSaveMessagesSelected(ChatActivity chatActivity) {
        if (chatActivity == null) return;
        ArrayList<MessageObject> messages = collectSelected(chatActivity);
        saveMessages(chatActivity, messages, true, () -> messages.equals(collectSelected(chatActivity)),
                () -> clearSelected(chatActivity));
    }

    public static void saveMessages(ChatActivity host, ArrayList<MessageObject> rows,
                                    boolean showFeedback, java.util.function.BooleanSupplier validSource,
                                    Runnable accepted) {
        if (host == null || host.isFinished || rows == null || rows.isEmpty()) return;
        int account = host.getCurrentAccount();
        UserConfig config = UserConfig.getInstance(account);
        long owner = config.getClientUserId();
        int login = config.loginTime;
        long target = getCustomChatID(account);
        if (owner <= 0 || target == 0 || UserConfig.selectedAccount != account) return;
        ArrayList<MessageObject> messages = new ArrayList<>(rows);
        int[] ids = new int[messages.size()];
        long[] dialogs = new long[messages.size()];
        for (int i = 0; i < messages.size(); i++) {
            MessageObject message = messages.get(i);
            if (message == null || message.messageOwner == null || message.currentAccount != account) return;
            ids[i] = message.getId();
            dialogs[i] = message.getDialogId();
        }

        java.util.function.BooleanSupplier current = () -> {
            if (host.isFinished || host.isRemovingFromStack() || host.getCurrentAccount() != account || UserConfig.selectedAccount != account
                    || config.getClientUserId() != owner || config.loginTime != login
                    || getCustomChatID(account) != target || validSource != null && !validSource.getAsBoolean()) return false;
            for (int i = 0; i < messages.size(); i++) {
                MessageObject message = messages.get(i);
                if (message.currentAccount != account || message.messageOwner == null || message.getId() != ids[i]
                        || message.getDialogId() != dialogs[i]) return false;
            }
            return true;
        };
        if (!current.getAsBoolean() || !canSave(host, account, owner, target, messages, true)) return;
        AlertsCreator.ensurePaidMessageConfirmation(account, target, messages.size(), price -> {
            if (!current.getAsBoolean() || !canSave(host, account, owner, target, messages, true)) return;
            if (price == null || price != AlertsCreator.getPaidMessagePrice(account, target)) {
                saveUnavailable(host, true, R.string.UnableForward);
                return;
            }
            int error = host.getSendMessagesHelper().sendMessage(messages, target, false, false, true,
                    0, 0, null, -1, price, 0, null,
                    () -> current.getAsBoolean() && canSave(host, account, owner, target, messages, false));
            if (error != 0) {
                AlertsCreator.showSendMediaAlert(error, host, host.getResourceProvider());
                return;
            }
            if (!current.getAsBoolean()) return;
            if (accepted != null) accepted.run();
            if (!showFeedback) return;
            host.createUndoView();
            if (host.getUndoView() != null
                    && !BulletinFactory.of(host).showForwardedBulletinWithTag(target, messages.size())) {
                host.getUndoView().showWithAction(target, UndoView.ACTION_FWD_MESSAGES, messages.size());
            }
        });
    }

    private static boolean canSave(ChatActivity host, int account, long owner, long target,
                                   ArrayList<MessageObject> messages, boolean explain) {
        return canForwardTo(host, account, owner, target, 0, messages, false, true, explain);
    }

    public static boolean canForwardTo(BaseFragment picker, long target, long topicId,
                                       ArrayList<MessageObject> messages, boolean comment) {
        return canForwardTo(picker, picker.getCurrentAccount(), picker.getUserConfig().getClientUserId(),
                target, topicId, messages, comment, false, true);
    }

    private static boolean canForwardTo(BaseFragment host, int account, long owner, long target, long topicId,
                                       ArrayList<MessageObject> messages, boolean comment, boolean saving, boolean explain) {
        MessagesController controller = MessagesController.getInstance(account);
        TLGen_Chat chat = null;
        TLGen_UserFull user = null;
        if (target != owner) {
            if (DialogObject.isUserDialog(target)) {
                if (org.telegram.messenger.UserObject.isDeleted(controller.getUser(target))) {
                    return saveUnavailable(host, explain, R.string.DialogNotAvailable);
                }
                user = controller.getUserFull(target);
            } else if (DialogObject.isChatDialog(target)) {
                chat = controller.getChat(-target);
                boolean managedThread = !saving && topicId != 0 && controller.isMonoForumWithManageRights(target);
                if (ChatObject.isNotInChat(chat) || chat.migrated_to != null
                        || topicId != 0 && !chat.forum && !managedThread
                        || !managedThread && (!ChatObject.canWriteToChat(chat) || !ChatObject.canSendMessages(chat)
                            || comment && !ChatObject.canSendPlain(chat))) {
                    return saveUnavailable(host, explain, R.string.UnableForward);
                }
                if (chat.forum && topicId == 0) {
                    TLRPC.TL_forumTopic general = controller.getTopicsController().findTopic(chat.id, 1);
                    if (general instanceof TLRPC.TL_forumTopicDeleted
                            || general != null && general.closed && !ChatObject.canManageTopic(account, chat, general)) {
                        return saveUnavailable(host, explain, R.string.TopicClosedByAdmin);
                    }
                }
            } else if (saving || !DialogObject.isEncryptedDialog(target)) {
                return saveUnavailable(host, explain, R.string.UnableForward);
            }
        }
        for (MessageObject message : messages) {
            if (message == null || message.deleted || message.messageOwner == null || message.currentAccount != account
                    || message.messageOwner.noforwards
                    || saving && (message.getId() <= 0 || message.scheduled || message.isSending() || !message.canForwardMessage()
                        || message.messageOwner.media instanceof TLRPC.TL_messageMediaPaidMedia)
                    || controller.isPeerNoForwards(message.getDialogId())) {
                return saveUnavailable(host, explain, R.string.UnableForward);
            }
            if (user != null && user.voice_messages_forbidden) {
                int error = MessageObject.isVoiceMessage(message.messageOwner) ? 7
                        : MessageObject.isRoundVideoMessage(message.messageOwner) ? 8 : 0;
                if (error != 0) {
                    if (explain) AlertsCreator.showSendMediaAlert(error, host, host.getResourceProvider());
                    return false;
                }
            }
            if (chat == null) continue;
            if (message.type == MessageObject.TYPE_TEXT && !ChatObject.canSendPlain(chat)) {
                return saveUnavailable(host, explain, R.string.UnableForward);
            }
            int error = SendMessagesHelper.canSendMessageToChat(chat, message);
            if (error != 0) {
                if (explain) AlertsCreator.showSendMediaAlert(error, host, host.getResourceProvider());
                return false;
            }
        }
        return true;
    }

    private static boolean saveUnavailable(BaseFragment host, boolean explain, int text) {
        if (explain && host.getFragmentView() != null && host.getParentActivity() != null) {
            BulletinFactory.of(host).createErrorBulletin(getString(text)).show();
        }
        return false;
    }

    public static ArrayList<MessageObject> getSelectedMessages(ChatActivity chatActivity) {
        return collectSelectedAndClear(chatActivity);
    }

    private static ArrayList<MessageObject> collectSelectedAndClear(ChatActivity chatActivity) {
        ArrayList<MessageObject> messages = collectSelected(chatActivity);
        if (chatActivity != null) clearSelected(chatActivity);
        return messages;
    }

    private static ArrayList<MessageObject> collectSelected(ChatActivity chatActivity) {
        ArrayList<MessageObject> fmessages = new ArrayList<>();
        if (chatActivity == null) return fmessages;

        for (int a = 1; a >= 0; a--) {
            ArrayList<Integer> ids = chatActivity.getSelectedMessagesIds(a);
            Collections.sort(ids);
            for (int b = 0; b < ids.size(); b++) {
                MessageObject mo = chatActivity.getSelectedMessage(a, ids.get(b));
                if (mo != null) {
                    fmessages.add(mo);
                }
            }
        }

        return fmessages;
    }

    private static void clearSelected(ChatActivity chatActivity) {
        chatActivity.clearSelectionMode();
        chatActivity.updatePinnedMessageView(true);
        chatActivity.updateVisibleRows();
    }

    public static void forwardMessages(ChatActivity chatActivity, ArrayList<MessageObject> arrayList, boolean fromMyName, boolean notify, int scheduleDate, long did) {
        if (chatActivity == null || arrayList == null || arrayList.isEmpty()) return;
        if ((scheduleDate != 0) == (chatActivity.getChatMode() == ChatActivity.MODE_SCHEDULED)) {
            chatActivity.waitingForSendingMessageLoad = true;
        }
        SendMessagesHelper helper = SendMessagesHelper.getInstance(chatActivity.getCurrentAccount());
        AlertsCreator.showSendMediaAlert(
                helper.sendMessage(arrayList, did == 0 ? chatActivity.getDialogId() : did, fromMyName, false, notify, scheduleDate, null, -1, 0),
                chatActivity, chatActivity.getResourceProvider()
        );
    }

    public static void createShareAlertSelected(ChatActivity chatActivity) {
        if (chatActivity == null) return;

        final MessageObject fwd = chatActivity.getForwardingMessage();
        final MessageObject.GroupedMessages fwdGroup = chatActivity.getForwardingMessageGroup();
        final ArrayList<Integer> sel0 = chatActivity.getSelectedMessagesIds(0);
        final ArrayList<Integer> sel1 = chatActivity.getSelectedMessagesIds(1);

        if (fwd == null && sel0.isEmpty() && sel1.isEmpty()) return;

        final ArrayList<MessageObject> fmessages = new ArrayList<>();
        if (fwd != null) {
            if (fwdGroup != null) {
                fmessages.addAll(fwdGroup.messages);
            } else {
                fmessages.add(fwd);
            }

        } else {

            fmessages.addAll(collectSelectedAndClear(chatActivity));
        }

        chatActivity.hideActionMode();
        chatActivity.updatePinnedMessageView(true);
        chatActivity.updateVisibleRows();

        final ChatActivity cf = chatActivity;
        chatActivity.showDialog(new ShareAlert(
                chatActivity.getContext(), chatActivity, fmessages, null, null,
                ChatObject.isChannel(chatActivity.getCurrentChat()),
                null, null, false, false, false, null, chatActivity.getResourceProvider()
        ) {
            @Override
            public void dismissInternal() {
                super.dismissInternal();
                AndroidUtilities.requestAdjustResize(cf.getParentActivity(), cf.getClassGuid());
                if (cf.getChatActivityEnterView() != null && cf.getChatActivityEnterView().getVisibility() == View.VISIBLE) {
                    if (cf.getFragmentView() != null) cf.getFragmentView().requestLayout();
                }
            }

            @Override
            protected void onSend(LongSparseArray<TLGen_Dialog> dids, int count, TLRPC.TL_forumTopic topic, boolean showToast) {
                cf.createUndoView();
                if (cf.getUndoView() == null || !showToast) return;
                if (dids.size() == 1) {
                    cf.getUndoView().showWithAction(dids.valueAt(0).id, UndoView.ACTION_FWD_MESSAGES, count, topic, null, null);
                } else {
                    cf.getUndoView().showWithAction(0L, UndoView.ACTION_FWD_MESSAGES, count, (Object) dids.size(), null, null);
                }
            }
        });
        AndroidUtilities.setAdjustResizeToNothing(chatActivity.getParentActivity(), chatActivity.getClassGuid());
        if (chatActivity.getFragmentView() != null) chatActivity.getFragmentView().requestLayout();
    }

    public static void injectChatActivityAvatarOnClickNew(
            ChatActivity chatActivity,
            ChatActivity.ChatMessageCellDelegate chatMessageCellDelegate,
            ChatMessageCell cell,
            TLGen_User user,
            boolean enableMention,
            boolean enableSearchMessages
    ) {
        if (chatActivity == null || chatActivity.getContext() == null) return;

        final TLGen_Chat currentChat = chatActivity.getCurrentChat();
        final TLGen_ChatFull chatInfo = chatActivity.getCurrentChatInfo();

        final ArrayList<TLRPC.ChatParticipant> participants = new ArrayList<>();
        if (chatInfo != null && chatInfo.participants != null && chatInfo.participants.participants != null) {
            participants.addAll(chatInfo.participants.participants);
        }
        TLRPC.ChatParticipant participantMatch = null;
        for (int i = 0; i < participants.size(); i++) {
            if (participants.get(i).user_id == user.id) {
                participantMatch = participants.get(i);
                break;
            }
        }
        final TLRPC.ChatParticipant participant = participantMatch;
        final boolean isChatParticipant = participant != null;

        ItemOptions opts = ItemOptions.makeOptions(chatActivity, cell)
                .add(R.drawable.msg_discussion, getString(R.string.SendMessage), () -> chatMessageCellDelegate.openDialog(cell, user))
                .addIf(enableMention, R.drawable.msg_mention, getString(R.string.Mention), () -> chatMessageCellDelegate.appendMention(user))
                .addIf(enableSearchMessages, R.drawable.msg_search, getString(R.string.AvatarPreviewSearchMessages), () -> chatActivity.openSearchWithUser(user))
                .addIf(ChatObject.canBlockUsers(currentChat) && isChatParticipant, R.drawable.msg_remove, getString(R.string.KickFromGroup), () -> {
                    MessagesController mc = chatActivity.getMessagesController();
                    mc.deleteParticipantFromChat(currentChat.id, mc.getUser(user.id));
                })
                .addIf(ChatObject.hasAdminRights(currentChat) && isChatParticipant, R.drawable.msg_permissions, getString(R.string.ChangePermissions), () -> {
                    openRightsEditor(chatActivity, user, participant,            1);
                })
                .addIf(ChatObject.canAddAdmins(currentChat) && isChatParticipant, R.drawable.msg_admins, getString(R.string.EditAdminRights), () -> {
                    openRightsEditor(chatActivity, user, participant,            0);
                });

        if (participant != null && participant.date != 0) {
            opts = opts.addGap().addText(LocaleController.formatJoined((long) participant.date), 13);
        }

        opts.addGap()
                .addProfile(user, getString(R.string.ViewProfile), () -> chatMessageCellDelegate.openProfile(user))
                .setGravity(Gravity.LEFT)
                .forceBottom(true)
                .translate(0f, -AndroidUtilities.dp(48f))
                .setDrawScrim(false)
                .setBlur(true)
                .show();
    }

    private static void openRightsEditor(ChatActivity chatActivity, TLGen_User user, TLRPC.ChatParticipant participant, int type) {
        TLGen_Chat currentChat = chatActivity.getCurrentChat();
        TLGen_ChatFull chatInfo = chatActivity.getCurrentChatInfo();

        TLRPC.ChannelParticipant channelParticipant = null;
        if (ChatObject.isChannel(currentChat) && participant instanceof TLRPC.TL_chatChannelParticipant) {
            channelParticipant = ((TLRPC.TL_chatChannelParticipant) participant).channelParticipant;
        }

        ChatRightsEditActivity frag = new ChatRightsEditActivity(
                user.id,
                chatInfo != null ? chatInfo.id : currentChat.id,
                channelParticipant != null ? channelParticipant.admin_rights : null,
                currentChat.default_banned_rights,
                channelParticipant != null ? channelParticipant.banned_rights : null,
                channelParticipant != null ? channelParticipant.rank : null,
                type,
                true,
                false,
                null
        );
        chatActivity.presentFragment(frag);
    }

    public static void injectChatActivityMsgSlideAction(ChatActivity chatActivity, MessageObject msg, boolean isChannel, int classGuid) {
        if (chatActivity == null || msg == null) return;
        switch (AppConfig.messageSlideAction) {
            case AppConfig.SLIDE_REPLY: {
                chatActivity.showFieldPanelForReply(msg);
                break;
            }
            case AppConfig.SLIDE_SAVE: {
                saveMessages(chatActivity, new ArrayList<>(Collections.singletonList(msg)), true, null, null);
                break;
            }
            case AppConfig.SLIDE_TRANSLATE: {
                if (msg.messageOwner == null || msg.messageOwner.message == null) return;
                String text = msg.messageOwner.message;
                String toLang = TranslateAlert2.getToLanguage();
                TranslateAlert2 alert = TranslateAlert2.showAlert(
                        chatActivity.getContext(), chatActivity, chatActivity.getCurrentAccount(),
                        "und", toLang, text, msg.messageOwner.entities, false,
                        null, () -> chatActivity.dimBehindView(false)
                );
                if (alert != null) {
                    alert.setDimBehindAlpha(100);
                    alert.setDimBehind(true);
                }
                break;
            }

            case AppConfig.SLIDE_DIRECT_SHARE: {
                ArrayList<MessageObject> one = new ArrayList<>();
                one.add(msg);
                final ChatActivity cf = chatActivity;
                chatActivity.showDialog(new ShareAlert(chatActivity.getParentActivity(), one, null, isChannel, null, false) {
                    @Override
                    public void dismissInternal() {
                        super.dismissInternal();
                        AndroidUtilities.requestAdjustResize(cf.getParentActivity(), classGuid);
                        if (cf.getChatActivityEnterView() != null && cf.getChatActivityEnterView().getVisibility() == View.VISIBLE) {
                            if (cf.getFragmentView() != null) cf.getFragmentView().requestLayout();
                        }
                        cf.updatePinnedMessageView(true);
                    }
                });
                AndroidUtilities.setAdjustResizeToNothing(chatActivity.getParentActivity(), classGuid);
                if (chatActivity.getFragmentView() != null) chatActivity.getFragmentView().requestLayout();
                break;
            }
        }
    }

    public static void showSearchMessageFilterSelector(ChatActivity chatActivity) {
        if (chatActivity == null) return;
        final var apply = chatActivity.captureSearchMediaFilterChoice();
        if (apply == null) return;

        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Integer> values = new ArrayList<>();

        labels.add(getString(R.string.NM_CH_SearchFilter_None));        values.add(AppConfig.FILTER_NONE);
        labels.add(getString(R.string.NM_CH_SearchFilter_Photos));      values.add(AppConfig.FILTER_PHOTOS);
        labels.add(getString(R.string.NM_CH_SearchFilter_Videos));      values.add(AppConfig.FILTER_VIDEOS);
        labels.add(getString(R.string.NM_CH_SearchFilter_VoiceMessages)); values.add(AppConfig.FILTER_VOICE_MESSAGES);
        labels.add(getString(R.string.NM_CH_SearchFilter_VideoMessages)); values.add(AppConfig.FILTER_VIDEO_MESSAGES);
        labels.add(getString(R.string.NM_CH_SearchFilter_Files));       values.add(AppConfig.FILTER_FILES);
        labels.add(getString(R.string.NM_CH_SearchFilter_Music));       values.add(AppConfig.FILTER_MUSIC);
        labels.add(getString(R.string.NM_CH_SearchFilter_GIFs));        values.add(AppConfig.FILTER_GIFS);
        labels.add(getString(R.string.NM_CH_SearchFilter_Geolocation)); values.add(AppConfig.FILTER_GEO);
        labels.add(getString(R.string.NM_CH_SearchFilter_Contacts));    values.add(AppConfig.FILTER_CONTACTS);
        labels.add(getString(R.string.NM_CH_SearchFilter_MyMentions));  values.add(AppConfig.FILTER_MENTIONS);

        final int currentIndex = Math.max(0, values.indexOf(AppConfig.messagesSearchFilter));

        PopupHelper.showSimpleAlert(
                chatActivity.getContext(),
                chatActivity.getResourceProvider(),
                getString(R.string.NM_CH_SearchFilter),
                labels.toArray(new CharSequence[0]),
                currentIndex,
                i -> apply.accept(values.get(i))
        );
    }

    public static void showJsonMenu(JsonBottomSheet sa, FrameLayout field, MessageObject messageObject) {
        if (sa == null || messageObject == null || messageObject.messageOwner == null) return;

        ItemOptions opts = ItemOptions.makeOptions(sa.getContainer(), sa.resourcesProvider, field)
                .addIf(
                        !(messageObject.messageOwner instanceof TLRPC.TL_messageService),
                        R.drawable.msg_info,
                        formatString(R.string.NM_JsonSwitchParser, sa.isJacksonSupportedAndEnabled() ? "Gson" : "Jackson"),
                        () -> {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                AppConfig.toggleJacksonJSON_Provider();
                                sa.dismiss();
                                JsonBottomSheet.showAlert(sa.getContext(), sa.resourcesProvider, sa.fragment, messageObject, null);
                            } else {
                                BulletinFactory.of(sa.getContainer(), sa.resourcesProvider)
                                        .createSimpleBulletin(R.raw.error, getString(R.string.NM_JsonJacksonRequiresAndroid))
                                        .show();
                            }
                        }
                )
                .add(
                        R.drawable.msg_calendar2,
                        formatString(R.string.NM_JsonDateValue, ResourcesUtils.createDateAndTimeForJSON(messageObject.messageOwner.date)),
                        () -> {
                            AndroidUtilities.addToClipboard(ResourcesUtils.createDateAndTimeForJSON((long) messageObject.messageOwner.date));
                            BulletinFactory.of(sa.getContainer(), sa.resourcesProvider)
                                    .createCopyBulletin(getString(R.string.TextCopied))
                                    .show();
                        }
                ).makeMultiline(false);

        final CharSequence mediaDateLabel;
        if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.document != null) {
            mediaDateLabel = formatString(R.string.NM_JsonMediaDateValue,
                    ResourcesUtils.createDateAndTimeForJSON(messageObject.messageOwner.media.document.date));
        } else if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.photo != null) {
            mediaDateLabel = formatString(R.string.NM_JsonMediaDateValue,
                    ResourcesUtils.createDateAndTimeForJSON(messageObject.messageOwner.media.photo.date));
        } else {
            mediaDateLabel = getString(R.string.NM_JsonMediaDateUnavailable);
        }
        opts.add(R.drawable.msg_calendar2, mediaDateLabel, () -> {
            String textToCopy = "";
            if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.document != null) {
                textToCopy = ResourcesUtils.createDateAndTimeForJSON((long) messageObject.messageOwner.media.document.date);
            } else if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.photo != null) {
                textToCopy = ResourcesUtils.createDateAndTimeForJSON((long) messageObject.messageOwner.media.photo.date);
            }
            if (!textToCopy.isEmpty()) {
                AndroidUtilities.addToClipboard(textToCopy);
                BulletinFactory.of(sa.getContainer(), sa.resourcesProvider)
                        .createCopyBulletin(getString(R.string.TextCopied))
                        .show();
            }
        }).makeMultiline(false);

        final CharSequence dcLabel;
        if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.document != null) {
            dcLabel = formatString(R.string.NM_JsonMediaDcValue, messageObject.messageOwner.media.document.dc_id);
        } else if (messageObject.messageOwner.media != null && messageObject.messageOwner.media.photo != null) {
            dcLabel = formatString(R.string.NM_JsonMediaDcValue, messageObject.messageOwner.media.photo.dc_id);
        } else {
            dcLabel = getString(R.string.NM_JsonMediaDcUnavailable);
        }
        opts.add(R.drawable.msg_info, dcLabel, () -> {}).makeMultiline(false);

        String restrictions = ProfileActivityHelper.getRestrictionReasons(messageObject.messageOwner.restriction_reason);
        if (restrictions != null && !restrictions.isEmpty()) {
            opts.addGap().addText(restrictions, 13);
        }

        opts.setDimAlpha(100)
                .translate(-AndroidUtilities.dp(15f), 0f)
                .show();
    }

    public static TLGen_MessagesFilter getSearchFilterType() {
        switch (AppConfig.messagesSearchFilter) {
            case AppConfig.FILTER_PHOTOS:         return new TLGen_MessagesFilter_inputMessagesFilterPhotos();
            case AppConfig.FILTER_VIDEOS:         return new TLGen_MessagesFilter_inputMessagesFilterVideo();
            case AppConfig.FILTER_VOICE_MESSAGES: return new TLGen_MessagesFilter_inputMessagesFilterVoice();
            case AppConfig.FILTER_VIDEO_MESSAGES: return new TLGen_MessagesFilter_inputMessagesFilterRoundVideo();
            case AppConfig.FILTER_FILES:          return new TLGen_MessagesFilter_inputMessagesFilterDocument();
            case AppConfig.FILTER_MUSIC:          return new TLGen_MessagesFilter_inputMessagesFilterMusic();
            case AppConfig.FILTER_GIFS:           return new TLGen_MessagesFilter_inputMessagesFilterGif();
            case AppConfig.FILTER_GEO:            return new TLGen_MessagesFilter_inputMessagesFilterGeo();
            case AppConfig.FILTER_CONTACTS:       return new TLGen_MessagesFilter_inputMessagesFilterContacts();
            case AppConfig.FILTER_MENTIONS:       return new TLGen_MessagesFilter_inputMessagesFilterMyMentions();
            default:                                  return new TLGen_MessagesFilter_inputMessagesFilterEmpty();
        }
    }
}
