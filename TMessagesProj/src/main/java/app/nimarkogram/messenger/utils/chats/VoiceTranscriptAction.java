/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.utils.chats;

import android.text.TextUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.TLGen_Chat;
import org.telegram.tlgen.TLGen_InputPeer_inputPeerEmpty;
import org.telegram.tlgen.TLGen_TranscriptionTimestamp;
import org.telegram.tlgen.TLGen_Updates;
import org.telegram.tlgen.TLMethod_messages_editMessage;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.TranscribeButton;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

public final class VoiceTranscriptAction {
    private static final HashSet<Target> sending = new HashSet<>();
    private static final WeakHashMap<TLRPC.Message, Boolean> acknowledged = new WeakHashMap<>();

    private record Target(int account, long uid, int loginTime, long dialogId, int id) {
        boolean sameLogin() {
            UserConfig user = UserConfig.getInstance(account);
            return uid != 0 && user.getClientUserId() == uid && user.loginTime == loginTime;
        }
    }

    private final Target target;
    private final TLRPC.Message owner;
    private final long documentId;
    private final int editDate;
    private final String text;
    private final int[] words;
    private boolean prompted;
    private boolean confirmed;

    private VoiceTranscriptAction(MessageObject row) {
        UserConfig user = UserConfig.getInstance(row.currentAccount);
        target = new Target(row.currentAccount, user.getClientUserId(), user.loginTime, row.getDialogId(), row.getId());
        owner = row.messageOwner;
        documentId = row.getDocument().id;
        editDate = owner.edit_date;
        text = owner.voiceTranscription;
        words = owner.voiceTranscriptionWords == null ? null : owner.voiceTranscriptionWords.clone();
    }

    public static VoiceTranscriptAction forMessage(MessageObject row) {
        if (!eligible(row)) return null;
        VoiceTranscriptAction action = new VoiceTranscriptAction(row);
        return action.target.sameLogin() && !sending.contains(action.target) ? action : null;
    }

    private static boolean eligible(MessageObject row) {
        if (row == null || row.messageOwner == null || row.deleted || row.scheduled || row.translated
                || row.searchType == ChatActivity.SEARCH_FEED || row.getId() <= 0 || !row.isSent() || row.isEditing()
                || !row.isVoice() || row.isVoiceOnce() || row.isSecretMedia() || TranscribeButton.isSecret(row)
                || row.getDocument() == null || row.getDocument().id == 0 || !row.isVoiceTranscriptionOpen()
                || TranscribeButton.isTranscribing(row) || UserConfig.selectedAccount != row.currentAccount) return false;
        TLRPC.Message message = row.messageOwner;
        if (!message.out || message.peer_id == null || message.transcribed || !TextUtils.isEmpty(message.message)
                || !message.voiceTranscriptionLocal || !message.voiceTranscriptionFinal || message.voiceTranscriptionId != 0
                || TextUtils.isEmpty(message.voiceTranscription) || message.voiceTranscription.length() > 8192
                || message.voiceTranscription.trim().isEmpty() || acknowledged.containsKey(message)) return false;
        TLGen_Chat chat = message.peer_id.channel_id == 0 ? null
                : MessagesController.getInstance(row.currentAccount).getChat(message.peer_id.channel_id);
        return row.canEditMessage(chat);
    }

    private boolean current(MessageObject row, BooleanSupplier bound) {
        return bound.getAsBoolean() && target.sameLogin() && row.messageOwner == owner
                && row.currentAccount == target.account && row.getDialogId() == target.dialogId && row.getId() == target.id
                && eligible(row) && row.getDocument().id == documentId && owner.edit_date == editDate
                && text.equals(owner.voiceTranscription) && Arrays.equals(words, owner.voiceTranscriptionWords)
                && !sending.contains(target);
    }

    private static boolean visible(ChatActivity screen, Target target) {
        return screen != null && !screen.isFinished && !screen.isPaused() && screen.isLastFragment()
                && screen.getParentActivity() != null && screen.getCurrentAccount() == target.account
                && UserConfig.selectedAccount == target.account && target.sameLogin() && screen.getDialogId() == target.dialogId;
    }

    private static void failed(ChatActivity screen, Target target) {
        if (visible(screen, target)) {
            BulletinFactory.of(screen).createSimpleBulletin(R.raw.error, LocaleController.getString(R.string.EditMessageError)).show();
        }
    }

    public void confirm(ChatActivity screen, MessageObject row, BooleanSupplier bound) {
        if (prompted || !visible(screen, target)) return;
        prompted = true;
        if (!current(row, bound)) {
            failed(screen, target);
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(screen.getParentActivity(), screen.getResourceProvider())
                .setTitle(LocaleController.getString(R.string.NM_SaveVoiceTranscript))
                .setMessage(LocaleController.getString(R.string.NM_SaveVoiceTranscriptConfirm) + "\n\n" + text)
                .setNegativeButton(LocaleController.getString(R.string.Cancel), null)
                .setPositiveButton(LocaleController.getString(R.string.Add), (d, which) -> {
                    if (confirmed || !d.isShowing() || screen.getVisibleDialog() != d || !visible(screen, target)) return;
                    confirmed = true;
                    if (!current(row, bound)) {
                        failed(screen, target);
                        return;
                    }
                    submit(screen);
                }).create();
        screen.showDialog(dialog);
    }

    private void submit(ChatActivity screen) {
        MessagesController controller = MessagesController.getInstance(target.account);
        TLMethod_messages_editMessage req = new TLMethod_messages_editMessage();
        req.peer = controller.getInputPeer(target.dialogId);
        if (req.peer == null || req.peer instanceof TLGen_InputPeer_inputPeerEmpty) {
            failed(screen, target);
            return;
        }
        req.id = target.id;
        req.message = text;
        req.transcribed = true;
        req.transcription_timestamps = timestamps(words, text.length());
        if (!sending.add(target)) return;
        Delivery delivery = new Delivery(target, screen, owner);
        try {
            ConnectionsManager.getInstance(target.account).sendRequest(req, delivery);
        } catch (RuntimeException e) {
            delivery.onCancelled();
        }
    }

    private static ArrayList<TLGen_TranscriptionTimestamp> timestamps(int[] words, int length) {
        if (words == null || words.length == 0 || words.length % 4 != 0 || words.length > 2048 * 4) return null;
        ArrayList<TLGen_TranscriptionTimestamp> stamps = new ArrayList<>(words.length / 4);
        int lastOffset = -1, lastTime = -1;
        for (int i = 0; i < words.length; i += 4) {
            if (words[i] <= lastOffset || words[i] >= length || words[i + 2] < 0 || words[i + 2] < lastTime) return null;
            TLGen_TranscriptionTimestamp stamp = new TLGen_TranscriptionTimestamp();
            stamp.offset = lastOffset = words[i];
            stamp.time_ms = lastTime = words[i + 2];
            stamps.add(stamp);
        }
        return stamps;
    }

    private static final class Delivery implements ConnectionsManager.RequestDelegateWithCancellation {
        private final Target target;
        private final WeakReference<ChatActivity> screen;
        private final WeakReference<TLRPC.Message> owner;
        private final AtomicBoolean finished = new AtomicBoolean();

        Delivery(Target target, ChatActivity screen, TLRPC.Message owner) {
            this.target = target;
            this.screen = new WeakReference<>(screen);
            this.owner = new WeakReference<>(owner);
        }

        @Override public void run(TLObject response, TLRPC.TL_error error) {
            if (!finished.compareAndSet(false, true)) return;
            final boolean ok = error == null && response instanceof TLGen_Updates && target.sameLogin();
            try {
                if (ok) MessagesController.getInstance(target.account).processUpdates((TLGen_Updates) response, false);
            } finally {
                AndroidUtilities.runOnUIThread(() -> {
                    sending.remove(target);
                    if (ok) {
                        TLRPC.Message message = owner.get();
                        if (message != null) acknowledged.put(message, true);
                    } else {
                        failed(screen.get(), target);
                    }
                });
            }
        }

        @Override public void onCancelled() {
            run(null, null);
        }
    }
}
