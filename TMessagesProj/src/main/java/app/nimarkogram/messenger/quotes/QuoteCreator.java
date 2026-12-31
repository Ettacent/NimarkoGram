/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import org.telegram.tlgen.*;
import android.Manifest;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.os.SystemClock;
import android.provider.MediaStore;
import android.text.Spanned;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.core.content.FileProvider;
import androidx.core.graphics.ColorUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.ImageReceiver;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SendMessagesHelper;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.ContentPageMotion;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.ChatActionCell;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Components.AnimatedEmojiSpan;
import org.telegram.ui.Components.AnimatedLinearLayout;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.MessagePreviewView;
import org.telegram.utils.wallpaper.drawable.MotionBackgroundDrawable;
import org.telegram.ui.Components.Paint.Views.EntityView;
import org.telegram.ui.Components.Paint.Views.MessageEntityView;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CancellationException;

import app.nimarkogram.messenger.MessageMenuInjector;
import app.nimarkogram.messenger.AppConfig;
import app.nimarkogram.messenger.notifications.InAppNotifications;

public final class QuoteCreator {

    public static final int MAX_MESSAGES = 20;
    static final int SCHEDULE_WHEN_ONLINE = 0x7FFFFFFE;
    private static final long MAX_EXPORT_PIXELS = 6_000_000L;
    private static final long LOW_MEMORY_EXPORT_PIXELS = 3_000_000L;
    private static final long MAX_LIVE_PREVIEW_PIXELS = 1_600_000L;
    private static final long MAX_SNAPSHOT_PREVIEW_PIXELS = 2_000_000L;
    private static final int MAX_SNAPSHOT_PREVIEW_SIDE = 4_096;

    private static final float MAX_INLINE_PHOTO_ASPECT_RATIO = 3f;
    private static final long PREVIEW_REVEAL_DURATION = 150L;
    private static final long MEDIA_PREVIEW_SETTLE_TIMEOUT_MS = 500L;
    private static final long MEDIA_EXPORT_SETTLE_TIMEOUT_MS = 1_200L;
    private static final long EXPORT_FEEDBACK_DELAY_MS = 180L;
    private static final int MEDIA_PREVIEW_SETTLE_MIN_FRAMES = 1;
    private static final long CACHE_LIFETIME_MS = 24L * 60L * 60L * 1000L;
    private static final DispatchQueue EXPORT_QUEUE = new DispatchQueue(
            "quoteExportQueue",
            true,
            Process.THREAD_PRIORITY_BACKGROUND
    );
    private static final int LEGACY_SAVE_PERMISSION_REQUEST = 7412;
    private static final Object LEGACY_SAVE_LOCK = new Object();
    private static PendingLegacySave pendingLegacySave;

    private QuoteCreator() {
    }

    public static AnimatedLinearLayout getNotificationPanel(BaseFragment owner) {
        if (owner == null || !(owner.visibleDialog instanceof QuoteSheet.QuoteDialog)) return null;
        return ((QuoteSheet.QuoteDialog) owner.visibleDialog).panelFor(owner);
    }

    private static boolean canSnapshotPreview(int width, int height) {
        return width > 0 && height > 0
                && Math.max(width, height) <= MAX_SNAPSHOT_PREVIEW_SIDE
                && (long) width * height <= MAX_SNAPSHOT_PREVIEW_PIXELS;
    }

    public static boolean onRequestPermissionsResult(
            ChatActivity chatActivity,
            int requestCode,
            int[] grantResults
    ) {
        if (requestCode != LEGACY_SAVE_PERMISSION_REQUEST) return false;
        PendingLegacySave pending;
        QuoteSheet quoteSheet;
        synchronized (LEGACY_SAVE_LOCK) {
            pending = pendingLegacySave;
            if (pending == null) return true;
            quoteSheet = pending.quoteSheet.get();
            if (quoteSheet != null && quoteSheet.chatActivity != chatActivity) return true;
            pendingLegacySave = null;
        }
        if (quoteSheet == null) return true;
        if (!quoteSheet.canPublishGallerySave(pending.file, pending.generation)) return true;
        boolean granted = grantResults != null
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            quoteSheet.saving = false;
            quoteSheet.setBusy(false, null);
            quoteSheet.showSheetStatus(R.string.NM_QC_Failed);
            return true;
        }
        quoteSheet.saveToGallery(pending.file, pending.generation);
        return true;
    }

    public static boolean canCreate(
            ChatActivity chatActivity,
            MessageObject selectedObject,
            MessageObject.GroupedMessages selectedObjectGroup
    ) {
        if (!isChatEligible(chatActivity)) return false;
        ArrayList<MessageObject> messages = new ArrayList<>();
        if (selectedObjectGroup != null && selectedObjectGroup.messages != null) {
            messages.addAll(selectedObjectGroup.messages);
        } else if (selectedObject != null) {
            messages.add(selectedObject);
        }
        return !messages.isEmpty() && messages.size() <= MAX_MESSAGES && areMessagesEligible(chatActivity, messages);
    }

    public static void open(
            ChatActivity chatActivity,
            MessageObject selectedObject,
            MessageObject.GroupedMessages selectedObjectGroup
    ) {
        ArrayList<MessageObject> messages = new ArrayList<>();
        if (selectedObjectGroup != null && selectedObjectGroup.messages != null) {
            messages.addAll(selectedObjectGroup.messages);
        } else if (selectedObject != null) {
            messages.add(selectedObject);
        }
        open(chatActivity, messages);
    }

    public static void openSelection(ChatActivity chatActivity) {
        if (!isChatEligible(chatActivity)) return;
        QuoteOwner owner = new QuoteOwner(chatActivity);
        ArrayList<MessageObject> messages = collectSelection(chatActivity);
        AndroidUtilities.runOnUIThread(() -> {
            if (!owner.isCurrent(chatActivity)) return;
            ArrayList<MessageObject> current = collectSelection(chatActivity);
            if (messages.size() != current.size()) return;
            for (int i = 0; i < messages.size(); i++) {
                if (messages.get(i) != current.get(i)) return;
            }
            if (canOpenMessages(chatActivity, messages)) {
                chatActivity.clearSelectionMode(true, () -> {
                    if (owner.isCurrent(chatActivity) && collectSelection(chatActivity).isEmpty()) open(chatActivity, messages);
                });
            }
        });
    }

    private static final class QuoteOwner {
        final int account;
        final long uid;
        final long session;
        final long dialog;
        final long topic;
        final Activity activity;

        QuoteOwner(ChatActivity chat) {
            account = chat.getCurrentAccount();
            uid = UserConfig.getInstance(account).getClientUserId();
            session = InAppNotifications.session(account);
            dialog = chat.getDialogId();
            topic = chat.getThreadId();
            activity = chat.getParentActivity();
        }

        boolean isCurrent(ChatActivity chat) {
            return account == chat.getCurrentAccount() && InAppNotifications.isCurrent(account, uid, session)
                    && dialog == chat.getDialogId() && topic == chat.getThreadId()
                    && activity != null && activity == chat.getParentActivity()
                    && !activity.isFinishing() && !activity.isDestroyed() && isChatEligible(chat);
        }
    }

    public static void updateActionModeVisibility(ActionBarMenu actionMode, ChatActivity chatActivity) {
        if (actionMode == null) return;
        ArrayList<MessageObject> messages = collectSelection(chatActivity);
        boolean visible = isChatEligible(chatActivity)
                && !messages.isEmpty()
                && areMessagesEligible(chatActivity, messages);
        actionMode.setItemVisibility(
                MessageMenuInjector.OPTION_CREATE_QUOTE,
                visible ? View.VISIBLE : View.GONE
        );
    }

    private static boolean canOpenMessages(ChatActivity chatActivity, ArrayList<MessageObject> messages) {
        if (!isChatEligible(chatActivity) || messages.isEmpty()) {
            showError(chatActivity, R.string.NM_QC_Protected);
            return false;
        }
        if (messages.size() > MAX_MESSAGES) {
            showError(chatActivity, LocaleController.formatString(R.string.NM_QC_SelectLimit, MAX_MESSAGES));
            return false;
        }
        if (!areMessagesEligible(chatActivity, messages)) {
            showError(chatActivity, R.string.NM_QC_Protected);
            return false;
        }

        return true;
    }

    private static boolean open(ChatActivity chatActivity, ArrayList<MessageObject> source) {
        ArrayList<MessageObject> messages = normalize(source);
        if (!canOpenMessages(chatActivity, messages)) return false;
        Activity activity = chatActivity.getParentActivity();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }
        cleanupCache();
        QuoteSheet quoteSheet = new QuoteSheet(chatActivity, messages);
        return quoteSheet.show();
    }

    private static boolean isChatEligible(ChatActivity chatActivity) {
        return chatActivity != null && !chatActivity.isFinished && !chatActivity.isRemovingFromStack()
                && chatActivity.getCurrentAccount() == UserConfig.selectedAccount
                && UserConfig.isValidAccount(chatActivity.getCurrentAccount())
                && !SharedConfig.appLocked && !SharedConfig.isWaitingForPasscodeEnter
                && !chatActivity.isSecretChat()
                && !chatActivity.isPeerNoForwards()
                && !chatActivity.isReport();
    }

    private static boolean areMessagesEligible(ChatActivity chatActivity, ArrayList<MessageObject> messages) {
        for (MessageObject message : messages) {
            if (message == null || message.currentAccount != chatActivity.getCurrentAccount() || !isMessageEligible(message)) return false;
        }
        return true;
    }

    private static boolean isMessageEligible(MessageObject message) {
        if (message == null || message.messageOwner == null) return false;
        TLRPC.Message owner = message.messageOwner;
        long dialogId = dialogId(owner);
        return !owner.noforwards
                && (owner.restriction_reason == null || owner.restriction_reason.isEmpty())
                && !(owner instanceof TLRPC.TL_messageEmpty)
                && !(owner.media instanceof TLRPC.TL_messageMediaPaidMedia)
                && !DialogObject.isEncryptedDialog(dialogId)
                && !MessagesController.getInstance(message.currentAccount).isPeerNoForwards(dialogId)
                && !message.isRestrictedMessage
                && !message.isSponsored()
                && !message.isSecret()
                && !message.isSecretMedia()
                && !message.isEphemeral()
                && !message.isVoiceOnce()
                && !(owner.media != null && owner.media.ttl_seconds == Integer.MAX_VALUE
                    && (message.type == MessageObject.TYPE_ROUND_VIDEO || MessageObject.isRoundVideoMessage(owner)))
                && !message.isExpiredStory()
                && !message.needDrawBluredPreview();
    }

    static MessageObject eligibleReply(MessageObject message) {
        return eligibleReply(message, message.replyMessageObject);
    }

    private static MessageObject selectedOrLoadedReply(List<MessageObject> source, MessageObject message) {
        if (message.replyMessageObject != null && !(message.replyMessageObject.messageOwner instanceof TLRPC.TL_messageEmpty)) {
            return eligibleReply(message);
        }
        TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
        if (header == null || header.reply_to_msg_id == 0 || header.reply_to_ephemeral) return null;
        long dialog = header.reply_to_peer_id == null ? dialogId(message.messageOwner)
                : DialogObject.getPeerDialogId(header.reply_to_peer_id);
        for (MessageObject candidate : source) {
            if (candidate.currentAccount == message.currentAccount && candidate.getId() == header.reply_to_msg_id
                    && dialogId(candidate.messageOwner) == dialog) return eligibleReply(message, candidate);
        }
        return null;
    }

    private static MessageObject eligibleReply(MessageObject message, MessageObject reply) {
        TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
        if (header == null || header.reply_to_msg_id == 0 || header.reply_to_ephemeral
                || !isMessageEligible(reply) || reply.currentAccount != message.currentAccount || reply.getId() != header.reply_to_msg_id) {
            return null;
        }
        long expected = header.reply_to_peer_id == null ? dialogId(message.messageOwner)
                : DialogObject.getPeerDialogId(header.reply_to_peer_id);
        long referenced = dialogId(reply.messageOwner);
        if (expected == 0 || expected != referenced) return null;
        if (header.quote_rich != null && !header.quote_rich.isEmpty() && TextUtils.isEmpty(header.quote_text)) return null;
        if (!TextUtils.isEmpty(header.quote_text) && (reply.messageOwner.action != null
                || QuotePrivacyText.replyExcerptStart(header, QuotePrivacyText.excerptSource(reply)) < 0)) return null;
        if (referenced != dialogId(message.messageOwner)) {
            MessagesController controller = MessagesController.getInstance(reply.currentAccount);
            if (referenced > 0 ? controller.getUserFull(referenced) == null
                    : controller.getChat(-referenced) == null) return null;
        }
        return reply;
    }

    static long dialogId(TLRPC.Message owner) {
        if (owner.dialog_id != 0 || owner.peer_id == null) return owner.dialog_id;
        if (owner.peer_id.user_id != 0 && owner.from_id != null
                && !owner.out && owner.guestchat_via_from == null) {
            return owner.from_id.user_id;
        }
        return DialogObject.getPeerDialogId(owner.peer_id);
    }

    private static ArrayList<MessageObject> collectSelection(ChatActivity chatActivity) {
        ArrayList<MessageObject> result = new ArrayList<>();
        if (chatActivity == null) return result;
        for (int index = 0; index < 2; index++) {
            ArrayList<Integer> ids = chatActivity.getSelectedMessagesIds(index);
            for (int i = 0; i < ids.size(); i++) {
                MessageObject message = chatActivity.getSelectedMessage(index, ids.get(i));
                if (message != null) result.add(message);
            }
        }
        return normalize(result);
    }

    private static ArrayList<MessageObject> normalize(ArrayList<MessageObject> source) {
        ArrayList<MessageObject> result = new ArrayList<>();
        if (source == null) return result;
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < source.size(); i++) {
            MessageObject message = source.get(i);
            if (message == null || message.messageOwner == null) continue;
            String key = message.currentAccount + ":" + dialogId(message.messageOwner) + ":" + message.getId();
            if (seen.add(key)) result.add(message);
        }
        Collections.sort(result, (left, right) -> {
            int date = Integer.compare(left.messageOwner.date, right.messageOwner.date);
            if (date != 0) return date;
            int dialog = Long.compare(dialogId(left.messageOwner), dialogId(right.messageOwner));
            if (dialog != 0) return dialog;
            return Integer.compare(left.getId(), right.getId());
        });
        return result;
    }

    private static void showError(ChatActivity chatActivity, int stringId) {
        showError(chatActivity, LocaleController.getString(stringId));
    }

    private static void showError(ChatActivity chatActivity, CharSequence text) {
        Activity activity = chatActivity != null ? chatActivity.getParentActivity() : null;
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()
                && BulletinFactory.canShowBulletin(chatActivity)) {
            BulletinFactory.of(chatActivity).createErrorBulletin(text, chatActivity.getResourceProvider())
                    .hideAfterBottomSheet(false).show();
        }
    }

    private static void sendRenderedQuote(ChatActivity chat, File file, boolean asDocument) {
        SendMessagesHelper.SendingMediaInfo media = new SendMessagesHelper.SendingMediaInfo();
        media.path = file.getAbsolutePath();
        if (!asDocument) media.requestHighQualitySinglePhoto();
        ArrayList<SendMessagesHelper.SendingMediaInfo> items = new ArrayList<>(1);
        items.add(media);
        SendMessagesHelper.prepareSendingMedia(
                chat.getAccountInstance(), items, chat.getDialogId(), null, chat.getThreadMessage(),
                null, null, asDocument, false, null, true, 0, 0, chat.getChatMode(),
                false, null, chat.getMessageChatSendParams(), 0, false, 0,
                chat.getSendMonoForumPeerId(), chat.getSendMessageSuggestionParams());
    }

    private static File getCacheDirectory() {
        Context context = ApplicationLoader.applicationContext;
        File base = context.getExternalCacheDir();
        if (base == null) {
            base = context.getExternalFilesDir(null);
        }
        if (base == null) {
            base = context.getCacheDir();
        }
        return new File(base, "quote_creator");
    }

    private static void cleanupCache() {
        Utilities.globalQueue.postRunnable(() -> {
            File directory = getCacheDirectory();
            File[] files = directory.listFiles();
            if (files == null) return;
            long cutoff = System.currentTimeMillis() - CACHE_LIFETIME_MS;
            for (File file : files) {
                if (file.isFile() && file.lastModified() < cutoff && !file.delete()) {
                    FileLog.d("Unable to remove old quote image " + file.getAbsolutePath());
                }
            }
        });
    }

    private static void scheduleCacheCleanup(File file) {
        if (file == null) return;
        Utilities.globalQueue.postRunnable(() -> {
            if (file.isFile()
                    && System.currentTimeMillis() - file.lastModified() >= CACHE_LIFETIME_MS
                    && !file.delete()) {
                FileLog.d("Unable to remove quote image " + file.getAbsolutePath());
            }
        }, CACHE_LIFETIME_MS);
    }

    private static final class StagedGallerySave {
        private final File source;
        private Uri pendingUri;
        private File legacyStage;
        private File legacyDirectory;

        private StagedGallerySave(File source) {
            this.source = source;
        }

        static StagedGallerySave prepare(File source) {
            StagedGallerySave item = new StagedGallerySave(source);
            try (InputStream input = new FileInputStream(source);
                 OutputStream output = item.openStage()) {
                copyStream(input, output);
            } catch (Throwable error) {
                FileLog.e(error);
                item.discard();
                return null;
            }
            return item;
        }

        private OutputStream openStage() throws IOException {
            String folder = "NimarkoGram";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, source.getName());
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folder);
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                pendingUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (pendingUri == null) throw new IOException("Unable to create gallery item");
                OutputStream output = resolver.openOutputStream(pendingUri, "w");
                if (output == null) throw new IOException("Unable to open gallery item");
                return output;
            }
            File cache = ApplicationLoader.applicationContext.getExternalCacheDir();
            if (cache == null) throw new IOException("External cache unavailable");
            legacyDirectory = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), folder);
            if (!legacyDirectory.isDirectory() && !legacyDirectory.mkdirs() && !legacyDirectory.isDirectory()) {
                throw new IOException("Unable to create gallery directory");
            }
            File stagingDirectory = new File(cache, folder);
            if (!stagingDirectory.isDirectory() && !stagingDirectory.mkdirs() && !stagingDirectory.isDirectory()) {
                throw new IOException("Unable to create gallery staging directory");
            }
            long cutoff = System.currentTimeMillis() - CACHE_LIFETIME_MS;
            File[] abandoned = stagingDirectory.listFiles((dir, name) -> name.startsWith(".quote_") && name.endsWith(".tmp"));
            if (abandoned != null) {
                for (File file : abandoned) {
                    if (file.isFile() && file.lastModified() < cutoff && !file.delete()) {
                        FileLog.d("Unable to remove old gallery stage");
                    }
                }
            }
            legacyStage = File.createTempFile(".quote_", ".tmp", stagingDirectory);
            return new FileOutputStream(legacyStage);
        }

        void publish() throws IOException {
            if (pendingUri != null) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                if (ApplicationLoader.applicationContext.getContentResolver().update(pendingUri, values, null, null) <= 0) {
                    throw new IOException("Unable to publish gallery item");
                }
            } else {
                File destination = uniqueFile(legacyDirectory, source.getName());
                if (!destination.createNewFile()) throw new IOException("Gallery name already in use");
                boolean published = false;
                try {
                    if (!legacyStage.renameTo(destination)) throw new IOException("Unable to publish gallery file");
                    AndroidUtilities.addMediaToGallery(destination);
                    published = true;
                } finally {
                    if (!published && !destination.delete()) FileLog.d("Unable to remove failed gallery file");
                }
            }
        }

        void discard() {
            try {
                if (pendingUri != null) {
                    ApplicationLoader.applicationContext.getContentResolver().delete(pendingUri, null, null);
                } else if (legacyStage != null && !legacyStage.delete() && legacyStage.exists()) {
                    FileLog.d("Unable to remove staged gallery file");
                }
            } catch (Throwable error) {
                FileLog.e(error);
            }
        }
    }

    private static File uniqueFile(File directory, String fileName) {
        File candidate = new File(directory, fileName);
        if (!candidate.exists()) return candidate;
        int dot = fileName.lastIndexOf('.');
        String name = dot > 0 ? fileName.substring(0, dot) : fileName;
        String extension = dot > 0 ? fileName.substring(dot) : "";
        for (int index = 1; index < 10_000; index++) {
            candidate = new File(directory, name + " (" + index + ")" + extension);
            if (!candidate.exists()) return candidate;
        }
        return new File(directory, name + "_" + System.currentTimeMillis() + extension);
    }

    private static void copyStream(InputStream input, OutputStream output) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        output.flush();
    }

    private static final class PendingLegacySave {
        final WeakReference<QuoteSheet> quoteSheet;
        final File file;
        final int generation;

        PendingLegacySave(QuoteSheet quoteSheet, File file, int generation) {
            this.generation = generation;
            this.quoteSheet = new WeakReference<>(quoteSheet);
            this.file = file;
        }
    }

    private enum ExportAction {
        SEND,
        SAVE,
        SHARE
    }

    private static final class TextSnapshot {
        private static final int[] NONE = new int[0];
        private final String body, quote;
        private final int quoteOffset;
        private final boolean explicitOffset;
        private final int[] ranges, quoteRanges;
        private final byte[] quoteOption, richText;
        private final PollSnapshot poll;

        TextSnapshot(TLRPC.Message source) {
            TLRPC.MessageReplyHeader header = source.reply_to;
            body = source.message;
            quote = header == null ? null : header.quote_text;
            quoteOffset = header == null ? 0 : header.quote_offset;
            explicitOffset = header != null && (header.flags & TLObject.FLAG_10) != 0;
            ranges = copyRanges(source.entities);
            quoteRanges = copyRanges(header == null ? null : header.quote_entities);
            richText = QuoteRichMessage.snapshot(source);
            quoteOption = header == null || header.poll_option == null ? null : header.poll_option.clone();
            TLGen_Poll current = pollOf(source);
            poll = current == null ? null : new PollSnapshot(current);
        }

        boolean matches(TLRPC.Message source) {
            if (source == null || !TextUtils.equals(body, source.message) || !matchesRanges(source.entities, ranges)) return false;
            TLRPC.MessageReplyHeader header = source.reply_to;
            TLGen_Poll current = pollOf(source);
            return (poll == null ? current == null : poll.matches(current))
                    && TextUtils.equals(quote, header == null ? null : header.quote_text)
                    && (TextUtils.isEmpty(quote) || header.quote_offset == quoteOffset
                            && explicitOffset == ((header.flags & TLObject.FLAG_10) != 0))
                    && java.util.Arrays.equals(richText, QuoteRichMessage.snapshot(source))
                    && java.util.Arrays.equals(quoteOption, header == null ? null : header.poll_option)
                    && matchesRanges(header == null ? null : header.quote_entities, quoteRanges);
        }

        private static TLGen_Poll pollOf(TLRPC.Message source) {
            return source.media instanceof TLRPC.TL_messageMediaPoll media ? media.poll : null;
        }

        private static final class PollSnapshot {
            final long id;
            final PollLine question;
            final PollLine[] answers;

            PollSnapshot(TLGen_Poll poll) {
                id = poll.id;
                question = new PollLine(poll.question, null);
                answers = new PollLine[poll.answers == null ? 0 : poll.answers.size()];
                for (int i = 0; i < answers.length; i++) {
                    TLRPC.PollAnswer answer = poll.answers.get(i);
                    if (answer != null) answers[i] = new PollLine(answer.text, answer.option);
                }
            }

            boolean matches(TLGen_Poll current) {
                if (current == null || id != current.id || !question.matches(current.question, null)
                        || answers.length != (current.answers == null ? 0 : current.answers.size())) return false;
                for (int i = 0; i < answers.length; i++) {
                    TLRPC.PollAnswer answer = current.answers.get(i);
                    if (answer == null ? answers[i] != null
                            : answers[i] == null || !answers[i].matches(answer.text, answer.option)) return false;
                }
                return true;
            }
        }

        private static final class PollLine {
            private final String text;
            private final int[] ranges;
            private final byte[] option;

            PollLine(TLRPC.TL_textWithEntities line, byte[] option) {
                text = line == null ? null : line.text;
                ranges = copyRanges(line == null ? null : line.entities);
                this.option = option == null ? null : option.clone();
            }

            boolean matches(TLRPC.TL_textWithEntities line, byte[] option) {
                return TextUtils.equals(text, line == null ? null : line.text)
                        && java.util.Arrays.equals(this.option, option)
                        && matchesRanges(line == null ? null : line.entities, ranges);
            }
        }

        private static int rangeType(TLRPC.MessageEntity entity) {
            if (entity instanceof TLRPC.TL_messageEntitySpoiler) return TLRPC.TL_messageEntitySpoiler.constructor;
            if (entity instanceof TLRPC.TL_messageEntityFormattedDate) return TLRPC.TL_messageEntityFormattedDate.constructor;
            return 0;
        }

        private static int[] copyRanges(ArrayList<TLRPC.MessageEntity> entities) {
            if (entities == null) return NONE;
            int[] ranges = null;
            int count = 0;
            for (int i = 0; i < entities.size(); i++) {
                TLRPC.MessageEntity e = entities.get(i);
                int type = rangeType(e);
                if (type == 0 || e.length <= 0) continue;
                if (ranges == null) ranges = new int[entities.size() * 3];
                ranges[count++] = type;
                ranges[count++] = e.offset;
                ranges[count++] = e.length;
            }
            return count == 0 ? NONE : java.util.Arrays.copyOf(ranges, count);
        }

        private static boolean matchesRanges(ArrayList<TLRPC.MessageEntity> entities, int[] ranges) {
            int count = 0;
            for (int i = 0; entities != null && i < entities.size(); i++) {
                TLRPC.MessageEntity e = entities.get(i);
                int type = rangeType(e);
                if (type == 0 || e.length <= 0) continue;
                if (count == ranges.length || type != ranges[count]
                        || e.offset != ranges[count + 1] || e.length != ranges[count + 2]) return false;
                count += 3;
            }
            return count == ranges.length;
        }
    }

    private static final class QuoteSheet implements NotificationCenter.NotificationCenterDelegate {
        private final ChatActivity chatActivity;
        private final Activity activity;
        private final Theme.ResourcesProvider resourcesProvider;
        private final ArrayList<MessageObject> messages;
        private final String[] bodies;
        private static final class EditStep {
            final QuotePrivacy privacy;
            final int addedFlag;
            final int scroll, width, height, serial, direction, anchor, offset;
            final boolean bottom, exact;
            final float fontScale;

            EditStep(QuotePrivacy privacy, int addedFlag, ScrollView viewport, boolean exact, int serial,
                    int scroll, int anchor, int offset, boolean bottom) {
                this.privacy = privacy;
                this.addedFlag = addedFlag;
                this.serial = serial;
                this.exact = exact;
                this.scroll = scroll;
                this.anchor = anchor;
                this.offset = offset;
                this.bottom = bottom;
                width = viewport.getWidth();
                height = viewport.getHeight();
                direction = viewport.getLayoutDirection();
                fontScale = viewport.getResources().getConfiguration().fontScale;
            }

            QuotePrivacy undo(QuotePrivacy current) {
                return privacy.withHiddenFields(current.hiddenFields() & ~addedFlag);
            }

            boolean canRestore(QuotePrivacy restored, ScrollView viewport, int currentSerial) {
                return scroll >= 0 && serial == currentSerial
                        && width == viewport.getWidth() && height == viewport.getHeight()
                        && direction == viewport.getLayoutDirection()
                        && fontScale == viewport.getResources().getConfiguration().fontScale
                        && (restored == privacy || restored.covers(privacy) && privacy.covers(restored));
            }
        }

        private final ArrayDeque<EditStep> undoPrivacy = new ArrayDeque<>();
        private int scrollIntent;
        private EditStep exactScroll;
        private boolean scrollLayoutPending;
        private int previewBoundsHeight = -1;
        private int previewAnchorIntent;
        private ValueAnimator previewBoundsMotion;
        private QuotePrivacy privacy;
        private QuotePrivacyEditor privacyEditor;
        private final QuoteStudioLayout rootView;
        private final ContentPageMotion.LivePair inspectorMotion = new ContentPageMotion.LivePair();
        private final ScrollView scrollView;
        private final FrameLayout previewFrame;
        private final boolean canSendHere;
        private View inspectorView;
        private PrivacyChrome departingChrome;
        private ValueAnimator privacyReturn;
        private QuotePrivacyEditor leavingEditor;
        private View leavingView;
        private boolean inspectorChanged;
        private long inspectorEpoch;
        private QuoteCardView quoteCard;
        private QuoteCardView heldEditedPreview;
        private int heldViewportTop;
        private boolean revealRestoredPreview;
        private ValueAnimator undoReveal;
        private float undoProgress = 1f;
        private QuoteBitmapPreviewView bitmapPreview;
        private Bitmap previewBitmap;
        private QuoteDialog sheet;
        private volatile int previewGeneration;
        private int previewBuildStartedGeneration;
        private boolean previewReady;
        private boolean previewShown;
        private boolean editRebuildPosted;
        private int pendingScrollY;
        private int anchorIndex = -1, anchorOffset;
        private boolean anchorBottom;
        private int settledPreviewWidth = -1;
        private int settledPreviewHeight = -1;
        private int stablePreviewLayoutFrames;
        private boolean exporting;
        private boolean saving;
        private boolean rootAttached;
        private boolean notificationFocus;
        private volatile boolean dismissed;
        private volatile int exportGeneration;
        private File exportedFile;
        private boolean exportedAsDocument;
        private boolean exportedHasRoundedCorners;
        private int exportedWidth;
        private int exportedHeight;

        private final QuoteOwner quoteOwner;

        QuoteSheet(ChatActivity chatActivity, ArrayList<MessageObject> messages) {
            quoteOwner = new QuoteOwner(chatActivity);
            this.chatActivity = chatActivity;
            this.activity = chatActivity.getParentActivity();
            this.resourcesProvider = chatActivity.getResourceProvider();
            this.messages = messages;
            privacy = new QuotePrivacy(messages.size());
            bodies = new String[messages.size()];
            sourceText = new TextSnapshot[messages.size()];
            replyText = new TextSnapshot[messages.size()];
            staleReply = new boolean[messages.size()];
            for (int i = 0; i < bodies.length; i++) {
                MessageObject message = messages.get(i);
                bodies[i] = QuotePrivacyText.body(message);
                sourceText[i] = new TextSnapshot(message.messageOwner);
                MessageObject reply = selectedOrLoadedReply(messages, message);
                if (reply != null) replyText[i] = new TextSnapshot(reply.messageOwner);
            }

            Context context = activity;
            canSendHere = chatActivity.canSendMessage() && !chatActivity.isInScheduleMode() && !chatActivity.isReport();
            boolean compact = messages.size() == 1 && bodies[0].length() <= 160
                    && messages.get(0).messageOwner.action == null && (messages.get(0).messageOwner.media == null
                    || messages.get(0).messageOwner.media instanceof TLRPC.TL_messageMediaEmpty);
            rootView = new QuoteStudioLayout(context, resourcesProvider, canSendHere, compact, new QuoteStudioLayout.Actions() {
                @Override public void back() { navigateBack(); }
                @Override public void privacy() { if (privacyEditor != null) closePrivacy(); else openPrivacy(); }
                @Override public void undo() {
                    if (canEditPrivacy() && hasPrivacyUndo()) {
                        EditStep step = undoPrivacy.peek();
                        updatePrivacy(step.undo(privacy), step);
                    }
                }
                @Override public void primary() {
                    if (dismissed || sheet.isDismissed()) return;
                    if (exporting) {
                        if (exportCancelEnabled) cancelExport();
                    }
                    else if (privacyEditor != null) closePrivacy();
                    else export(canSendHere ? ExportAction.SEND : ExportAction.SHARE);
                }
                @Override public void save() { export(ExportAction.SAVE); }
                @Override public void share() { export(ExportAction.SHARE); }
            });

            scrollView = new ScrollView(context) {
                private boolean keepTouchForScrolling, recordedDrag;
                private float downY;
                private final int slop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();

                @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    super.onLayout(changed, left, top, right, bottom);
                    if (scrollLayoutPending && previewReady && scrollIntent == previewAnchorIntent) applyScrollAnchor(quoteCard);
                }

                @Override public boolean dispatchTouchEvent(MotionEvent e) {
                    if (privacyEditor != null && e.getActionMasked() != MotionEvent.ACTION_CANCEL) return false;
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        downY = e.getY();
                        recordedDrag = false;
                    }
                    return super.dispatchTouchEvent(e);
                }

                @Override public boolean dispatchHoverEvent(MotionEvent e) {
                    return privacyEditor == null && super.dispatchHoverEvent(e);
                }

                @Override public boolean requestChildRectangleOnScreen(View child, Rect rectangle, boolean immediate) {
                    return privacyEditor == null && super.requestChildRectangleOnScreen(child, rectangle, immediate);
                }

                @Override public boolean onGenericMotionEvent(MotionEvent event) {
                    if (privacyEditor != null) return false;
                    boolean handled = super.onGenericMotionEvent(event);
                    if (handled && event.getActionMasked() == MotionEvent.ACTION_SCROLL) scrollIntent++;
                    return handled;
                }

                @Override public boolean executeKeyEvent(android.view.KeyEvent event) {
                    if (privacyEditor != null) return false;
                    boolean handled = super.executeKeyEvent(event);
                    if (handled && event.getAction() == android.view.KeyEvent.ACTION_DOWN) scrollIntent++;
                    return handled;
                }

                @Override public boolean performAccessibilityAction(int action, android.os.Bundle args) {
                    if (privacyEditor != null) return false;
                    boolean handled = super.performAccessibilityAction(action, args);
                    if (handled && (action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                            || action == android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                            || action == android.R.id.accessibilityActionScrollUp || action == android.R.id.accessibilityActionScrollDown)) scrollIntent++;
                    return handled;
                }

                @Override
                public boolean onTouchEvent(MotionEvent event) {
                    int action = event.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        keepTouchForScrolling = canScrollVertically(-1);
                    } else if (action == MotionEvent.ACTION_MOVE && !recordedDrag && Math.abs(event.getY() - downY) > slop
                            && (canScrollVertically(-1) || canScrollVertically(1))) {
                        recordedDrag = true;
                        scrollIntent++;
                    }
                    if (keepTouchForScrolling && getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    boolean handled = super.onTouchEvent(event);
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                        keepTouchForScrolling = false;
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(false);
                        }
                    }
                    return handled;
                }
            };
            scrollView.setClipToPadding(false);
            scrollView.setFillViewport(true);
            scrollView.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scrollView.setVerticalFadingEdgeEnabled(true);
            scrollView.setFadingEdgeLength(AndroidUtilities.dp(10));

            previewFrame = new FrameLayout(context) {
                private final Paint surface = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override protected void dispatchDraw(Canvas canvas) {
                    if (previewShown && heldEditedPreview == null && (!previewReady || undoProgress < 1f)) {
                        int save = canvas.save();
                        clipUndo(canvas, false);
                        float left = getPaddingLeft(), right = getWidth() - getPaddingRight();
                        float center = scrollView.getScrollY() + scrollView.getHeight() * .5f;
                        float half = Math.min(AndroidUtilities.dp(66), scrollView.getHeight() * .4f);
                        float radius = AndroidUtilities.dp(16);
                        surface.setColor(Theme.getColor(Theme.key_dialogBackground, resourcesProvider));
                        canvas.drawRoundRect(left, center - half, right, center + half, radius, radius, surface);
                        surface.setColor(Theme.getColor(Theme.key_divider, resourcesProvider));
                        float inset = AndroidUtilities.dp(16);
                        float line = AndroidUtilities.dp(6);
                        for (int i = 0; i < 2; i++) {
                            float y = center + (i == 0 ? -2 : 1) * line;
                            canvas.drawRoundRect(left + inset, y, left + inset + (right - left - 2 * inset)
                                    * (i == 0 ? .66f : .42f), y + line, line, line, surface);
                        }
                        canvas.restoreToCount(save);
                    }
                    super.dispatchDraw(canvas);
                }

                @Override protected boolean drawChild(Canvas canvas, View child, long time) {
                    boolean held = child == heldEditedPreview;
                    if (!held && undoProgress >= 1f) return super.drawChild(canvas, child, time);
                    int save = canvas.save();
                    if (undoProgress < 1f) clipUndo(canvas, !held);
                    if (held) canvas.translate(0, heldViewportTop + scrollView.getScrollY() - child.getTop());
                    boolean more = super.drawChild(canvas, child, time);
                    canvas.restoreToCount(save);
                    return more;
                }

                private void clipUndo(Canvas canvas, boolean incoming) {
                    if (!previewReady) return;
                    boolean rtl = LocaleController.isRTL;
                    float edge = getWidth() * (rtl ? 1f - undoProgress : undoProgress);
                    boolean left = incoming != rtl;
                    canvas.clipRect(left ? 0 : edge, 0, left ? edge : getWidth(), getHeight());
                }

                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    int side = Math.max(AndroidUtilities.dp(12), (MeasureSpec.getSize(widthSpec) - AndroidUtilities.dp(540)) / 2);
                    if (getPaddingLeft() != side) setPadding(side, getPaddingTop(), side, getPaddingBottom());
                    super.onMeasure(widthSpec, previewBoundsHeight >= 0
                            ? MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED) : heightSpec);
                    if (previewBoundsHeight >= 0) {
                        setMeasuredDimension(getMeasuredWidth(), resolveSize(previewBoundsHeight, heightSpec));
                    } else if (heldEditedPreview != null && quoteCard != null && quoteCard.isBuildComplete()) {
                        int desired = getPaddingTop() + quoteCard.getMeasuredHeight() + getPaddingBottom();
                        setMeasuredDimension(getMeasuredWidth(), resolveSize(desired, heightSpec));
                    }
                }

                @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                    super.onLayout(changed, left, top, right, bottom);
                    if (quoteCard == null || !quoteCard.isBuildComplete()) return;
                    if (previewBoundsHeight < 0) return;
                    int cardHeight = quoteCard.getMeasuredHeight();
                    int viewport = Math.max(0, scrollView.getHeight() - getPaddingTop() - getPaddingBottom());
                    int topPadding = getPaddingTop() + Math.max(0, viewport - cardHeight) / 2;
                    int spare = Math.max(0, getHeight() - Math.max(cardHeight, viewport) - getPaddingTop() - getPaddingBottom());
                    if (anchorBottom) topPadding += spare;
                    else if (anchorIndex >= 0) {
                        int naturalAnchor = topPadding + quoteCard.anchorTop(anchorIndex) + anchorOffset;
                        topPadding += Math.min(spare, Math.max(0, pendingScrollY - naturalAnchor));
                    }
                    quoteCard.offsetTopAndBottom(topPadding - quoteCard.getTop());
                    if (bitmapPreview != null) bitmapPreview.offsetTopAndBottom(topPadding - bitmapPreview.getTop());
                }
            };
            previewFrame.setPadding(AndroidUtilities.dp(12), AndroidUtilities.dp(10), AndroidUtilities.dp(12), AndroidUtilities.dp(10));
            scrollView.setOnScrollChangeListener(
                    (view, scrollX, scrollY, oldScrollX, oldScrollY) -> {
                        if (previewReady) {
                            QuoteCardView card = quoteCard;
                            if (card != null && bitmapPreview == null) {
                                card.updateVisibleMediaState();
                            }
                        }
                    }
            );
            scrollView.addView(previewFrame, new ScrollView.LayoutParams(
                    ScrollView.LayoutParams.MATCH_PARENT,
                    ScrollView.LayoutParams.WRAP_CONTENT
            ));
            rootView.stage.addView(scrollView, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            rootView.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                private final ViewTreeObserver.OnPreDrawListener guard = () -> {
                    if (!dismissed) {
                        if (checkSourceProtection() && bitmapPreview != null && previewBitmap != null
                                && (quoteCard.getWidth() != previewBitmap.getWidth()
                                || quoteCard.getHeight() != previewBitmap.getHeight())) {
                            showLivePreview();
                            return false;
                        }
                    } else if (quoteCard != null && !canShowDepartingPreview()) {
                        rootView.stage.setVisibility(View.INVISIBLE);
                        releasePreview();
                    }
                    return true;
                };
                @Override public void onViewAttachedToWindow(View view) {
                    rootAttached = true;
                    view.getViewTreeObserver().addOnPreDrawListener(guard);
                }
                @Override public void onViewDetachedFromWindow(View view) {
                    rootAttached = false;
                    stopPreviewBoundsMotion();
                    previewBoundsHeight = -1;
                    publishNotificationFocus(false);
                    if (view.getViewTreeObserver().isAlive()) view.getViewTreeObserver().removeOnPreDrawListener(guard);
                    if (dismissed) releasePreview();
                    if (privacyReturn != null) {
                        stopPrivacyReturn();
                        settleEditedPage(privacyEditor != null);
                    }
                }
            });
            sheet = new QuoteDialog(context, resourcesProvider);
            sheet.setNativeCustomView(rootView);
            sheet.setApplyTopPadding(false);
            sheet.setApplyBottomPadding(false);
            sheet.useBackgroundTopPadding = false;
            sheet.fixNavigationBar();
            sheet.setOnDismissListener(this::onDismiss);
            sheet.setDelegate(new BottomSheet.BottomSheetDelegate() {
                @Override
                public void onOpenAnimationEnd() {
                    schedulePreviewBuild();
                }
            });
        }

        private final class QuoteDialog extends BottomSheet {
            private final AnimatedLinearLayout notificationPanel;

            QuoteDialog(Context context, Theme.ResourcesProvider colors) {
                super(context, true, colors);
                notificationPanel = new AnimatedLinearLayout(context);
                notificationPanel.setOrientation(LinearLayout.VERTICAL);
                notificationPanel.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                notificationPanel.setOnAnimatedHeightChangedListener(() -> {
                    if (notificationPanel.getMetadata().getTotalHeight() == 0) {
                        notificationPanel.postOnAnimation(notificationPanel::requestLayout);
                    }
                });
            }

            @Override protected void onCreate(Bundle state) {
                super.onCreate(state);
                int gap = AndroidUtilities.dp(8);
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
                params.setMargins(gap, AndroidUtilities.statusBarHeight + gap, gap, 0);
                getWindow().addContentView(notificationPanel, params);
            }

            @Override protected void processLegacyContainerInsets(WindowInsets insets) {
                super.processLegacyContainerInsets(insets);
                if (insets == null) return;
                int gap = AndroidUtilities.dp(8);
                int left = insets.getSystemWindowInsetLeft(), right = insets.getSystemWindowInsetRight();
                int top = insets.getSystemWindowInsetTop();
                int bottom = insets.getSystemWindowInsetBottom();
                if (Build.VERSION.SDK_INT >= 28 && insets.getDisplayCutout() != null) {
                    left = Math.max(left, insets.getDisplayCutout().getSafeInsetLeft());
                    right = Math.max(right, insets.getDisplayCutout().getSafeInsetRight());
                    top = Math.max(top, insets.getDisplayCutout().getSafeInsetTop());
                    bottom = Math.max(bottom, insets.getDisplayCutout().getSafeInsetBottom());
                }
                rootView.setSafeTopInset(top);
                if (notificationPanel.getParent() == null) return;
                FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) notificationPanel.getLayoutParams();
                if (params.leftMargin != left + gap || params.topMargin != top + gap
                        || params.rightMargin != right + gap || params.bottomMargin != bottom) {
                    params.setMargins(left + gap, top + gap, right + gap, bottom);
                    notificationPanel.setLayoutParams(params);
                }
            }

            AnimatedLinearLayout panelFor(BaseFragment owner) {
                if (owner != chatActivity || owner.getParentActivity() != activity || owner.isFinished
                        || owner.getCurrentAccount() != UserConfig.selectedAccount
                        || QuoteSheet.this.dismissed || isDismissed()
                        || !isShowing() || !rootAttached || !rootView.isShown()
                        || !rootView.hasWindowFocus() || activity.isFinishing() || activity.isDestroyed()
                        || !isSourceEligible()) return null;
                return notificationPanel.isAttachedToWindow() ? notificationPanel : null;
            }

            @Override public void onDismissAnimationStart() {
                super.onDismissAnimationStart();
                rootView.retirePrimary();
                stopPreviewBoundsMotion();
            }

            @Override public void onWindowFocusChanged(boolean hasFocus) {
                super.onWindowFocusChanged(hasFocus);
                publishNotificationFocus(hasFocus && chatActivity.visibleDialog == this && panelFor(chatActivity) != null);
            }

            @Override protected boolean canDismissWithTouchOutside() {
                return privacyEditor == null && leavingEditor == null && departingChrome == null
                        && privacyReturn == null && super.canDismissWithTouchOutside();
            }

            @Override public void onBackPressed() {
                if (privacyEditor != null) navigateBack();
                else super.onBackPressed();
            }
        }

        private void publishNotificationFocus(boolean focused) {
            if (notificationFocus == focused || !(activity instanceof LaunchActivity)) return;
            notificationFocus = focused;
            InAppNotifications.onQuotePanelFocusChanged((LaunchActivity) activity, focused);
        }

        boolean show() {
            ++previewGeneration;
            if (chatActivity.showDialog(sheet, false, dialog -> onDismiss()) == null) {
                onDismiss();
                return false;
            }
            NotificationCenter center = NotificationCenter.getInstance(chatActivity.getCurrentAccount());
            center.addObserver(this, NotificationCenter.replaceMessagesObjects);
            center.addObserver(this, NotificationCenter.messagesDeleted);
            center.addObserver(this, NotificationCenter.didUpdatePollResults);
            observingSources = true;
            publishNotificationFocus(getNotificationPanel(chatActivity) != null);
            schedulePreviewBuild();
            return true;
        }

        private void navigateBack() {
            rootView.clearMaskFeedback();
            if (privacyEditor == null) {
                sheet.dismiss();
            } else if (!privacyEditor.onBackPressed()) {
                closePrivacy();
            }
        }

        private void closePrivacy() {
            if (privacyEditor == null || dismissed || !checkSourceProtection()) return;
            QuotePrivacyEditor old = privacyEditor;
            View outgoing = inspectorView;
            boolean clean = previewReady && !inspectorChanged && !privacy.isEdited();
            boolean previewVisible = scrollView.getVisibility() == View.VISIBLE;
            long epoch = ++inspectorEpoch;
            old.setRouteActive(false);
            privacyEditor = null;
            inspectorView = null;
            scrollView.setVisibility(View.VISIBLE);
            scrollView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            scrollView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (clean) {
                leavingEditor = old;
                leavingView = outgoing;
                inspectorMotion.move(scrollView, outgoing, false, this::guardVisiblePair, () -> {
                    if (epoch == inspectorEpoch) disposeLeavingEditor();
                });
            } else {
                float lowerX = scrollView.getTranslationX();
                float upperX = outgoing.getTranslationX(), alpha = outgoing.getAlpha();
                inspectorMotion.finish();
                stopPrivacyReturn();
                if (ContentPageMotion.enabled() && rootView.stage.isShown()) {
                    if (!outgoing.isLaidOut()) layoutStagePage(outgoing);
                    departingChrome = new PrivacyChrome(outgoing, resourcesProvider, messages.size());
                    layoutStagePage(departingChrome);
                    rootView.stage.getOverlay().add(departingChrome);
                }
                old.dismiss();
                rootView.stage.removeView(outgoing);
                moveEditedPage(false, previewVisible ? lowerX : -privacyTravel(false), upperX, alpha);
            }
            sheet.setCanDismissWithSwipe(true);
            renderControls();
        }

        private float privacyTravel(boolean upper) {
            int width = rootView.stage.getWidth();
            boolean material = AppConfig.isMaterialAnimationEnabled();
            float distance = material ? width * .25f : AppConfig.isSpringAnimationEnabled()
                    ? width * (upper ? .35f : .25f) : Math.min(AndroidUtilities.dp(48), width);
            return LocaleController.isRTL ? -distance : distance;
        }

        private void moveEditedPage(boolean open, float lowerX, float upperX, float alpha) {
            View upper = open ? inspectorView : departingChrome;
            float fullTravel = privacyTravel(false);
            float endLower = open ? -fullTravel : 0f, endUpper = open ? 0f : privacyTravel(true);
            float endAlpha = open ? 1f : 0f;
            float remaining = Math.max(Math.abs(endAlpha - alpha), Math.abs(endLower - lowerX) / Math.max(1f, Math.abs(fullTravel)));
            scrollView.setVisibility(View.VISIBLE);
            if (upper == null || remaining < .001f || fullTravel == 0 || !rootView.stage.isShown()
                    || !ContentPageMotion.enabled()) {
                settleEditedPage(open);
                return;
            }
            scrollView.setTranslationX(lowerX);
            upper.setTranslationX(upperX);
            upper.setAlpha(alpha);
            ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
            privacyReturn = clock;
            boolean material = AppConfig.isMaterialAnimationEnabled();
            boolean spring = !material && AppConfig.isSpringAnimationEnabled();
            clock.setDuration(Math.max(32L, Math.round(Math.min(1f, remaining) * (material ? 360 : spring ? 320 : 150))));
            clock.setInterpolator(material || spring ? CubicBezierInterpolator.EASE_OUT_QUINT : CubicBezierInterpolator.EASE_OUT);
            clock.addUpdateListener(a -> {
                if (privacyReturn != a) return;
                float t = (float) a.getAnimatedValue();
                scrollView.setTranslationX(lowerX + (endLower - lowerX) * t);
                upper.setTranslationX(upperX + (endUpper - upperX) * t);
                upper.setAlpha(alpha + (endAlpha - alpha) * t);
                if (t >= 1f) settleEditedPage(open);
            });
            clock.start();
        }

        private void settleEditedPage(boolean open) {
            stopPrivacyReturn();
            scrollView.setVisibility(open ? View.INVISIBLE : View.VISIBLE);
            scrollView.setTranslationX(0f);
            if (open && inspectorView != null) {
                inspectorView.setTranslationX(0f);
                inspectorView.setAlpha(1f);
            }
            removeDepartingChrome();
        }

        private void stopPrivacyReturn() {
            if (privacyReturn != null) {
                privacyReturn.removeAllUpdateListeners();
                privacyReturn.cancel();
                privacyReturn = null;
            }
        }

        private void removeDepartingChrome() {
            if (departingChrome != null) {
                rootView.stage.getOverlay().remove(departingChrome);
                departingChrome = null;
            }
        }

        private void layoutStagePage(View page) {
            int width = scrollView.getWidth(), height = scrollView.getHeight();
            if (width <= 0 || height <= 0) return;
            page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            page.layout(scrollView.getLeft(), scrollView.getTop(), scrollView.getLeft() + width, scrollView.getTop() + height);
        }

        private boolean canEditPrivacy() {
            return previewShown && !dismissed && !actionsBusy;
        }

        private boolean hasPrivacyUndo() {
            return privacy.isEdited() && !undoPrivacy.isEmpty();
        }

        private EditStep recordPrivacyEdit(QuotePrivacy next, boolean settled) {
            int flag = privacy.hiddenFields() ^ next.hiddenFields();
            if (flag != 0 && !next.hides(flag)) {
                EditStep cancelled = null;
                for (Iterator<EditStep> steps = undoPrivacy.iterator(); steps.hasNext();) {
                    EditStep step = steps.next();
                    if (step.addedFlag == flag) {
                        steps.remove();
                        cancelled = step;
                        break;
                    }
                }
                if (!next.isEdited()) undoPrivacy.clear();
                return cancelled;
            }
            if (undoPrivacy.size() == 32) undoPrivacy.removeLast();
            undoPrivacy.push(new EditStep(privacy, flag, scrollView, settled || canUseExactScroll(), scrollIntent,
                    pendingScrollY, anchorIndex, anchorOffset, anchorBottom));
            return null;
        }

        private boolean canUseExactScroll() {
            return exactScroll != null && exactScroll.canRestore(privacy, scrollView, scrollIntent);
        }

        private void showLivePreview() {
            if (bitmapPreview == null) return;
            bitmapPreview.animate().cancel();
            bitmapPreview.release();
            previewFrame.removeView(bitmapPreview);
            bitmapPreview = null;
            previewBitmap = null;
            quoteCard.setAlpha(1f);
            quoteCard.setVisibility(View.VISIBLE);
            quoteCard.setStaticMediaActive(true);
            quoteCard.updateVisibleMediaState();
        }

        private void openPrivacy() {
            if (!canEditPrivacy() || !checkSourceProtection()) return;
            if (privacyEditor != null) return;
            if ((previewReady && !scrollLayoutPending) || scrollIntent != previewAnchorIntent) capturePreviewAnchor();
            showLivePreview();
            ++inspectorEpoch;
            boolean reversing = departingChrome != null;
            float lowerX = scrollView.getTranslationX();
            float upperX = reversing ? departingChrome.getTranslationX() : 0f;
            float alpha = reversing ? departingChrome.getAlpha() : 0f;
            stopPrivacyReturn();
            removeDepartingChrome();
            if (leavingEditor != null) {
                privacyEditor = leavingEditor;
                inspectorView = leavingView;
                leavingEditor = null;
                leavingView = null;
                privacyEditor.setRouteActive(true);
            } else {
                inspectorChanged = reversing || privacy.isEdited();
                privacyEditor = new QuotePrivacyEditor(activity, resourcesProvider, messages.size(), this::editorBody, privacy,
                        next -> updatePrivacy(next, null));
                privacyEditor.setSourceGuard(this::guardVisiblePair);
                privacyEditor.setOnCompactDetail(rootView::setCompactDetail);
                privacyEditor.setOnMaskApplied(rootView::showMaskFeedback);
                inspectorView = privacyEditor.createView();
                inspectorView.setBackgroundColor(Theme.getColor(Theme.key_dialogBackgroundGray, resourcesProvider));
                rootView.stage.addView(inspectorView, new FrameLayout.LayoutParams(-1, -1));
            }
            scrollView.cancelPendingInputEvents();
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0);
            try { scrollView.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
            scrollView.fling(0);
            scrollView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            if (scrollView.hasFocus()) scrollView.clearFocus();
            scrollView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            sheet.setCanDismissWithSwipe(false);
            if (reversing) moveEditedPage(true, lowerX, upperX, alpha);
            else inspectorMotion.move(scrollView, inspectorView, true, this::guardVisiblePair, null);
            renderControls();
        }

        private String editorBody(int index) {
            MessageObject message = messages.get(index);
            String snapshot = bodies[index];
            if (!snapshot.equals(QuotePrivacyText.body(message))) return "";
            return privacy.hiddenFields() == 0 ? snapshot : QuotePrivacyText.body(message, privacy.hiddenFields());
        }

        private boolean guardVisiblePair() {
            if (dismissed) return false;
            return checkSourceProtection();
        }

        private void disposeLeavingEditor() {
            if (leavingEditor == null) return;
            QuotePrivacyEditor old = leavingEditor;
            View child = leavingView;
            leavingEditor = null;
            leavingView = null;
            old.dismiss();
            if (child.getParent() == rootView.stage) rootView.stage.removeView(child);
        }

        private boolean updatePrivacy(QuotePrivacy next, EditStep restore) {
            if (!canEditPrivacy() || !checkSourceProtection() || next == privacy) return false;
            if (!hasCurrentText(next)) {
                showError(chatActivity, R.string.QuoteOutdated);
                return false;
            }
            if (restore != null) undoPrivacy.pop();
            if (privacyEditor != null) inspectorChanged = true;
            inspectorMotion.finish();
            disposeLeavingEditor();
            rootView.clearMaskFeedback();
            cancelUndoReveal();
            if (heldEditedPreview != null && !heldEditedPreview.privacy.covers(next)) discardHeldPreview();
            revealRestoredPreview = restore != null && privacyEditor == null;
            if (revealRestoredPreview && privacy.isEdited() && privacy.covers(next) && previewReady && bitmapPreview == null
                    && quoteCard != null && quoteCard.hasPrivacyEdits()) {
                discardHeldPreview();
                heldEditedPreview = quoteCard;
                heldViewportTop = quoteCard.getTop() - scrollView.getScrollY();
                quoteCard = null;
                heldEditedPreview.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                heldEditedPreview.setStaticMediaActive(false);
                heldEditedPreview.animate().cancel();
                heldEditedPreview.setAlpha(1f);
            }
            boolean userMoved = scrollLayoutPending && scrollIntent != previewAnchorIntent;
            boolean settled = previewReady && (!scrollLayoutPending || userMoved);
            if (privacyEditor == null && (settled || userMoved)) capturePreviewAnchor();
            EditStep bookmark = restore != null ? restore : recordPrivacyEdit(next, settled);
            privacy = next;
            if (restore != null && privacyEditor != null) privacyEditor.restoreRevision(next);
            exportedFile = null;
            ++exportGeneration;
            stopPreviewBoundsMotion();
            if (previewShown) {
                if (scrollView.getScrollY() > 0) scrollView.fling(0);
                previewBoundsHeight = previewFrame.getHeight();
            }
            previewAnchorIntent = scrollIntent;
            exactScroll = null;
            if (bookmark != null && bookmark.canRestore(next, scrollView, scrollIntent)) {
                pendingScrollY = bookmark.scroll;
                anchorIndex = bookmark.anchor;
                anchorOffset = bookmark.offset;
                anchorBottom = bookmark.bottom;
                if (bookmark.exact) exactScroll = bookmark;
            }
            scrollLayoutPending = true;
            previewReady = false;
            ++previewGeneration;
            renderControls();
            releasePreview();
            if (!editRebuildPosted) {
                editRebuildPosted = true;
                previewFrame.postOnAnimation(() -> {
                    editRebuildPosted = false;
                    startPreviewBuild(previewGeneration);
                });
            }
            return true;
        }

        private void renderControls() {
            if (privacyEditor != null) privacyEditor.setEditingEnabled(!actionsBusy && !dismissed);
            rootView.setRepeatExportGuard(repeatGuard == ExportAction.SAVE, repeatGuard == ExportAction.SHARE);
            rootView.render(privacyEditor != null, previewReady, previewShown, actionsBusy,
                    exportFeedbackVisible, exporting && exportCancelEnabled, hasPrivacyUndo());
        }

        private final TextSnapshot[] sourceText, replyText;
        private final boolean[] staleReply;
        private boolean sourceInvalidated;
        private boolean observingSources;

        @Override
        public void didReceivedNotification(int id, int account, Object... args) {
            if (dismissed || account != chatActivity.getCurrentAccount()) return;
            if (id == NotificationCenter.didUpdatePollResults) {
                onPollUpdate(account, (Long) args[0], (TLGen_Poll) args[1]);
                return;
            }
            final boolean deletion = id == NotificationCenter.messagesDeleted;
            if (!deletion && id != NotificationCenter.replaceMessagesObjects) return;
            boolean scheduled = deletion && (Boolean) args[2];
            long eventPeer = (Long) args[deletion ? 1 : 0];
            List<?> changed = (List<?>) args[deletion ? 0 : 1];
            for (int i = 0; i < messages.size(); i++) {
                MessageObject message = messages.get(i);
                if (message.currentAccount != account) continue;
                TLRPC.Message owner = message.messageOwner;
                if (owner == null) {
                    sourceInvalidated = true;
                    continue;
                }
                if ((!deletion || scheduled == chatActivity.isInScheduleMode())
                        && sourceChanged(message.getId(), owner.peer_id, dialogId(owner), deletion, eventPeer, changed)) {
                    sourceInvalidated = true;
                }
                TLRPC.MessageReplyHeader header = owner.reply_to;
                if (header != null && header.reply_to_msg_id != 0 && (!deletion || scheduled == header.reply_to_scheduled)) {
                    TLGen_Peer peer = header.reply_to_peer_id;
                    if (sourceChanged(header.reply_to_msg_id, peer == null ? owner.peer_id : peer,
                            peer == null ? dialogId(owner) : DialogObject.getPeerDialogId(peer), deletion, eventPeer, changed)) {
                        staleReply[i] = true;
                    }
                }
            }
            if (!hasCurrentText(privacy)) checkSourceProtection();
        }

        private void onPollUpdate(int account, long id, TLGen_Poll replacement) {
            boolean affected = false;
            for (int i = 0; i < sourceText.length; i++) {
                MessageObject message = messages.get(i);
                if (message.currentAccount != account) continue;
                TextSnapshot.PollSnapshot selected = sourceText[i].poll;
                if (selected != null && selected.id == id) {
                    affected = true;
                    if (replacement != null && !selected.matches(replacement)) sourceInvalidated = true;
                }
                captureLoadedReply(i, message);
                TextSnapshot.PollSnapshot reply = replyText[i] == null ? null : replyText[i].poll;
                if (reply != null && reply.id == id) {
                    affected = true;
                    if (replacement != null && !reply.matches(replacement)) staleReply[i] = true;
                }
            }
            if (affected && !hasCurrentText(privacy)) checkSourceProtection();
        }

        private boolean sourceChanged(int id, TLGen_Peer peer, long dialog, boolean deletion, long eventPeer, List<?> changed) {
            if (deletion) {
                return (peer == null ? 0 : peer.channel_id) == eventPeer && changed.contains(id);
            }
            if (eventPeer != dialog) return false;
            for (Object item : changed) {
                if (item instanceof MessageObject replacement && id == replacement.getId()
                        && chatActivity.getCurrentAccount() == replacement.currentAccount) return true;
            }
            return false;
        }

        private void captureLoadedReply(int i, MessageObject message) {
            if (replyText[i] != null) return;
            MessageObject reply = message.replyMessageObject;
            if (reply != null && reply.messageOwner != null
                    && (TextSnapshot.pollOf(reply.messageOwner) != null || reply.messageOwner.rich_message != null)
                    && eligibleReply(message) != null) {
                replyText[i] = new TextSnapshot(reply.messageOwner);
            }
        }

        private boolean hasCurrentText(QuotePrivacy state) {
            if (sourceInvalidated) return false;
            for (int i = 0; i < messages.size(); i++) {
                MessageObject message = messages.get(i);
                if (!sourceText[i].matches(message.messageOwner)) return false;
                captureLoadedReply(i, message);
                if (!state.hides(QuotePrivacy.REPLIES) && !state.isWholeMessageMasked(i)
                        && (replyText[i] != null || staleReply[i])) {
                    MessageObject reply = selectedOrLoadedReply(messages, message);
                    if (replyText[i] != null && (reply == null || !replyText[i].matches(reply.messageOwner))) return false;
                    if (staleReply[i] && reply != null) return false;
                }
            }
            return true;
        }

        private boolean isSourceEligible() {
            return quoteOwner.isCurrent(chatActivity) && areMessagesEligible(chatActivity, messages) && hasCurrentText(privacy)
                    && (quoteCard == null || quoteCard.hasEligibleReplies(messages))
                    && (heldEditedPreview == null || heldEditedPreview.hasEligibleReplies(messages));
        }

        private boolean checkSourceProtection() {
            if (dismissed) return false;
            if (isSourceEligible()) return true;
            rootView.stage.setVisibility(View.INVISIBLE);
            if (quoteOwner.isCurrent(chatActivity)) showError(chatActivity, hasCurrentText(privacy) ? R.string.NM_QC_Protected : R.string.QuoteOutdated);
            onDismiss();
            sheet.dismiss();
            return false;
        }

        private static boolean shouldAnimatePreview() {
            return SharedConfig.animationsEnabled()
                    && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled());
        }

        private void schedulePreviewBuild() {
            int generation = previewGeneration;
            if (!isPreviewBuildValid(generation) || previewBuildStartedGeneration == generation) {
                return;
            }
            previewBuildStartedGeneration = generation;
            previewFrame.postOnAnimation(() -> startPreviewBuild(generation));
        }

        private FrameLayout.LayoutParams cardLayoutParams() {
            return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        }

        private void startPreviewBuild(int generation) {
            if (!isPreviewBuildValid(generation) || !checkSourceProtection()) return;
            try {
                QuoteCardView card = new QuoteCardView(activity, chatActivity, messages, bodies, privacy);
                card.setAlpha(1f);
                card.setScaleX(1f);
                card.setScaleY(1f);
                card.setVisibility(View.INVISIBLE);
                quoteCard = card;
                previewFrame.addView(card, cardLayoutParams());
                if (previewShown && card.hasPrivacyEdits()) {
                    buildEditedRows(generation, card);
                } else {
                    previewFrame.postOnAnimation(() -> buildPreviewStep(generation));
                }
            } catch (Throwable error) {
                FileLog.e(error);
                failPreview(generation);
            }
        }

        private void buildEditedRows(int generation, QuoteCardView card) {
            if (!isPreviewBuildValid(generation) || quoteCard != card) return;
            try {
                long until = System.nanoTime() + 3_000_000L;
                for (int n = 0; n < 4; n++) {
                    if (!card.buildNextSegment()) {
                        revealEditedPreview(generation, card);
                        return;
                    }
                    if (System.nanoTime() >= until) break;
                }
                previewFrame.postOnAnimation(() -> buildEditedRows(generation, card));
            } catch (RuntimeException error) {
                FileLog.e(error);
                failPreview(generation);
            }
        }

        private void revealEditedPreview(int generation, QuoteCardView card) {
            ViewTreeObserver observer = previewFrame.getViewTreeObserver();
            observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                    if (isPreviewBuildValid(generation) && card == quoteCard) {
                        completePreview(generation, card);
                    }
                    return true;
                }
            });
        }

        private void buildPreviewStep(int generation) {
            QuoteCardView card = quoteCard;
            if (!isPreviewBuildValid(generation) || card == null) return;
            try {
                if (card.buildNextSegment()) {
                    previewFrame.postOnAnimation(() -> buildPreviewStep(generation));
                    return;
                }
                previewFrame.postOnAnimation(() -> finishPreview(generation));
            } catch (Throwable error) {
                FileLog.e(error);
                failPreview(generation);
            }
        }

        private void finishPreview(int generation) {
            QuoteCardView card = quoteCard;
            if (!isPreviewBuildValid(generation) || card == null || !card.isBuildComplete()) return;
            card.refreshMediaState();
            waitForPreviewMedia(
                    generation,
                    card,
                    SystemClock.uptimeMillis() + (previewShown ? 96L : MEDIA_PREVIEW_SETTLE_TIMEOUT_MS),
                    0
            );
        }

        private void waitForPreviewMedia(
                int generation,
                QuoteCardView card,
                long deadline,
                int frame
        ) {
            if (!isPreviewBuildValid(generation) || quoteCard != card) return;
            card.setStaticMediaActive(true);
            boolean pending = card.hasPendingStaticPreviewMedia();
            boolean presentationReady = card.isPresentationReady();
            if (presentationReady) {
                int width = card.getMeasuredWidth();
                int height = card.getMeasuredHeight();
                if (width == settledPreviewWidth && height == settledPreviewHeight) {
                    stablePreviewLayoutFrames++;
                } else {
                    settledPreviewWidth = width;
                    settledPreviewHeight = height;
                    stablePreviewLayoutFrames = 0;
                }
            }
            if ((frame < MEDIA_PREVIEW_SETTLE_MIN_FRAMES
                    || !presentationReady
                    || stablePreviewLayoutFrames < 1)
                    && SystemClock.uptimeMillis() < deadline) {
                previewFrame.postOnAnimation(
                        () -> waitForPreviewMedia(generation, card, deadline, frame + 1)
                );
                return;
            }
            long pixels = (long) card.getWidth() * card.getHeight();
            boolean snapshotCandidate = !previewShown && pixels > MAX_LIVE_PREVIEW_PIXELS
                    && canSnapshotPreview(card.getWidth(), card.getHeight())
                    && !card.requiresLivePreview();
            if (pending || !presentationReady || !snapshotCandidate) {
                completePreview(generation, card);
            } else {
                createBitmapPreview(generation, card);
            }
        }

        private void createBitmapPreview(int generation, QuoteCardView card) {
            int sourceWidth = card.getWidth();
            int sourceHeight = card.getHeight();
            if (!canSnapshotPreview(sourceWidth, sourceHeight)) {
                completePreview(generation, card);
                return;
            }
            int bitmapWidth = sourceWidth;
            int bitmapHeight = sourceHeight;
            EXPORT_QUEUE.postRunnable(() -> {
                if (dismissed || generation != previewGeneration) return;
                Bitmap bitmap;
                try {
                    bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888);
                } catch (Throwable error) {
                    FileLog.e(error);
                    AndroidUtilities.runOnUIThread(() -> completePreview(generation, card));
                    return;
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isPreviewBuildValid(generation) || quoteCard != card || !checkSourceProtection()) {
                        recycleBitmapLater(bitmap);
                        return;
                    }
                    if (card.getWidth() != bitmapWidth || card.getHeight() != bitmapHeight) {
                        recycleBitmapLater(bitmap);
                        completePreview(generation, card);
                        return;
                    }
                    previewBitmap = bitmap;
                    card.setPreviewSnapshotMode(true);
                    drawBitmapPreview(generation, card, bitmap);
                });
            });
        }

        private void drawBitmapPreview(
                int generation,
                QuoteCardView card,
                Bitmap bitmap
        ) {
            if (!isPreviewBuildValid(generation) || quoteCard != card || previewBitmap != bitmap) {
                card.setPreviewSnapshotMode(false);
                if (previewBitmap == bitmap) previewBitmap = null;
                recycleBitmapLater(bitmap);
                return;
            }
            try {
                Canvas canvas = new Canvas(bitmap);
                card.draw(canvas);
                canvas.setBitmap(null);
            } catch (Throwable error) {
                FileLog.e(error);
                card.setPreviewSnapshotMode(false);
                previewBitmap = null;
                recycleBitmapLater(bitmap);
                completePreview(generation, card);
                return;
            }
            card.setPreviewSnapshotMode(false);
            QuoteBitmapPreviewView preview = new QuoteBitmapPreviewView(activity, bitmap);
            bitmapPreview = preview;
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    card.getHeight(),
                    Gravity.CENTER
            );
            previewFrame.addView(preview, 1, params);
            card.setVisibility(View.INVISIBLE);
            card.setStaticMediaActive(false);
            completePreview(generation, card);
        }

        private void completePreview(int generation, QuoteCardView card) {
            if (!isPreviewBuildValid(generation) || quoteCard != card || previewReady
                    || !checkSourceProtection()) return;
            boolean restoring = previewShown;
            if (restoring && scrollIntent == previewAnchorIntent) applyScrollAnchor(card);
            boolean revealUndo = restoring && revealRestoredPreview && privacyEditor == null;
            boolean animate = (!restoring || revealUndo) && shouldAnimatePreview();
            View content = bitmapPreview != null ? bitmapPreview : card;
            content.animate().cancel();
            content.setAlpha(animate && !revealUndo ? 0f : 1f);
            content.setVisibility(View.VISIBLE);
            if (!animate || !revealUndo) {
                discardHeldPreview();
            }
            previewReady = true;
            previewShown = true;
            renderControls();
            if (restoring) {
                settlePreviewBounds(generation, card);
            }
            if (animate && revealUndo) {
                undoProgress = 0f;
                ValueAnimator clock = ValueAnimator.ofFloat(0f, 1f);
                undoReveal = clock;
                clock.setDuration(PREVIEW_REVEAL_DURATION);
                clock.setInterpolator(CubicBezierInterpolator.EASE_BOTH);
                clock.addUpdateListener(a -> {
                    if (undoReveal != a) return;
                    undoProgress = (float) a.getAnimatedValue();
                    card.setAlpha(.84f + .16f * Math.min(1f, 3f * undoProgress));
                    previewFrame.invalidate();
                    if (undoProgress >= 1f) {
                        undoReveal = null;
                        discardHeldPreview();
                        card.updateVisibleMediaState();
                    }
                });
                clock.start();
            } else if (animate) {
                previewFrame.postOnAnimation(() -> {
                    if (!isPreviewBuildValid(generation) || quoteCard != card
                            || content != (bitmapPreview != null ? bitmapPreview : quoteCard)) {
                        return;
                    }
                    content.animate()
                            .alpha(1f)
                            .setDuration(PREVIEW_REVEAL_DURATION)
                            .setInterpolator(CubicBezierInterpolator.EASE_BOTH)
                            .withEndAction(() -> {
                                if (isPreviewBuildValid(generation) && quoteCard == card) {
                                    if (bitmapPreview == null) card.updateVisibleMediaState();
                                }
                            })
                            .start();
                });
            } else if (bitmapPreview == null) {
                card.updateVisibleMediaState();
            }
        }

        private void stopPreviewBoundsMotion() {
            if (previewBoundsMotion != null) {
                previewBoundsMotion.removeAllListeners();
                previewBoundsMotion.removeAllUpdateListeners();
                previewBoundsMotion.cancel();
                previewBoundsMotion = null;
            }
        }

        private void settlePreviewBounds(int generation, QuoteCardView card) {
            final int height = Math.max(scrollView.getHeight(), previewFrame.getPaddingTop()
                    + card.getMeasuredHeight() + previewFrame.getPaddingBottom());
            if (previewBoundsHeight <= 0 || previewBoundsHeight == height || !scrollView.isShown()
                    || !shouldAnimatePreview() || !ContentPageMotion.enabled()) {
                previewBoundsHeight = -1;
                previewFrame.requestLayout();
                restorePreviewScroll(generation);
                return;
            }
            final ValueAnimator clock = ValueAnimator.ofInt(previewBoundsHeight, height);
            previewBoundsMotion = clock;
            clock.setDuration(220);
            clock.setInterpolator(CubicBezierInterpolator.EASE_OUT);
            clock.addUpdateListener(a -> {
                if (previewBoundsMotion != a || !isPreviewBuildValid(generation)) return;
                int next = (int) a.getAnimatedValue();
                if (previewBoundsHeight != next) {
                    previewBoundsHeight = next;
                    previewFrame.requestLayout();
                }
            });
            clock.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator a) {
                    if (previewBoundsMotion != a) return;
                    previewBoundsMotion = null;
                    previewBoundsHeight = -1;
                    previewFrame.requestLayout();
                    if (isPreviewBuildValid(generation)) restorePreviewScroll(generation);
                }
            });
            clock.start();
        }

        private void restorePreviewScroll(int generation) {
            ViewTreeObserver observer = previewFrame.getViewTreeObserver();
            observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    if (observer.isAlive()) observer.removeOnPreDrawListener(this);
                    if (isPreviewBuildValid(generation)) {
                        if (scrollIntent == previewAnchorIntent) applyScrollAnchor(quoteCard);
                        if (privacyEditor != null) capturePreviewAnchor();
                        exactScroll = null;
                        scrollLayoutPending = false;
                    }
                    return true;
                }
            });
        }

        private void capturePreviewAnchor() {
            pendingScrollY = scrollIntent == 0 ? 0 : scrollView.getScrollY();
            anchorIndex = -1;
            anchorBottom = pendingScrollY > 0 && !scrollView.canScrollVertically(1);
            QuoteCardView card = quoteCard != null ? quoteCard : heldEditedPreview;
            if (card == null || !card.isBuildComplete() || card.getHeight() == 0) return;
            if (pendingScrollY > 0 && !anchorBottom) {
                int localY = pendingScrollY - card.getTop();
                anchorIndex = card.findAnchor(localY);
                anchorOffset = localY - card.anchorTop(anchorIndex);
            }
        }

        private void applyScrollAnchor(QuoteCardView card) {
            if (card == null) return;
            int y = pendingScrollY;
            if (!canUseExactScroll()) {
                if (anchorBottom) y = previewFrame.getHeight();
                else if (anchorIndex >= 0) y = card.getTop() + card.anchorTop(anchorIndex) + anchorOffset;
            }
            scrollView.scrollTo(0, Math.max(0, y));
        }

        private static void recycleBitmapLater(Bitmap bitmap) {
            if (bitmap == null || bitmap.isRecycled()) return;
            AndroidUtilities.runOnUIThread(() -> {
                if (!bitmap.isRecycled()) bitmap.recycle();
            }, 500L);
        }

        private boolean isPreviewBuildValid(int generation) {
            return !dismissed
                    && generation == previewGeneration
                    && activity != null
                    && !activity.isFinishing()
                    && !activity.isDestroyed();
        }

        private void failPreview(int generation) {
            if (!isPreviewBuildValid(generation)) return;
            showError(chatActivity, R.string.NM_QC_Failed);
            sheet.dismiss();
        }

        private boolean canShowDepartingPreview() {
            return !SharedConfig.appLocked && !SharedConfig.isWaitingForPasscodeEnter
                    && UserConfig.selectedAccount == chatActivity.getCurrentAccount()
                    && !activity.isFinishing() && !activity.isDestroyed() && isSourceEligible();
        }

        private void onDismiss() {
            if (dismissed) return;
            final boolean keepPreview = rootAttached && sheet.isDismissed() && previewReady && quoteCard != null
                    && privacyEditor == null && heldEditedPreview == null && undoReveal == null
                    && rootView.stage.getVisibility() == View.VISIBLE && canShowDepartingPreview();
            dismissed = true;
            if (observingSources) {
                NotificationCenter center = NotificationCenter.getInstance(chatActivity.getCurrentAccount());
                center.removeObserver(this, NotificationCenter.replaceMessagesObjects);
                center.removeObserver(this, NotificationCenter.messagesDeleted);
                center.removeObserver(this, NotificationCenter.didUpdatePollResults);
                observingSources = false;
            }
            rootView.retirePrimary();
            stopPreviewBoundsMotion();
            previewBoundsHeight = -1;
            scrollLayoutPending = false;
            rootView.removeCallbacks(revealExportFeedback);
            rootView.removeCallbacks(enableExportCancel);
            rootView.removeCallbacks(unlockRepeatExport);
            AndroidUtilities.removeFromParent(sheet.notificationPanel);
            publishNotificationFocus(false);
            ++inspectorEpoch;
            inspectorMotion.finish();
            disposeLeavingEditor();
            stopPrivacyReturn();
            removeDepartingChrome();
            cancelUndoReveal();
            rootView.clearMaskFeedback();
            undoPrivacy.clear();
            exactScroll = null;
            previewGeneration++;
            exportGeneration++;
            if (privacyEditor != null) {
                privacyEditor.dismiss();
                privacyEditor = null;
            }
            synchronized (LEGACY_SAVE_LOCK) {
                if (pendingLegacySave != null && pendingLegacySave.quoteSheet.get() == this) {
                    pendingLegacySave = null;
                }
            }
            if (keepPreview) {
                rootView.stage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
                quoteCard.animate().cancel();
                quoteCard.setStaticMediaActive(false);
                if (bitmapPreview != null) bitmapPreview.animate().cancel();
            } else {
                releasePreview();
            }
        }

        private void cancelUndoReveal() {
            if (undoReveal != null) {
                undoReveal.removeAllUpdateListeners();
                undoReveal.cancel();
                undoReveal = null;
                if (quoteCard != null) quoteCard.setAlpha(1f);
            }
            undoProgress = 1f;
            previewFrame.invalidate();
        }

        private void discardHeldPreview() {
            if (heldEditedPreview == null) return;
            heldEditedPreview.animate().cancel();
            heldEditedPreview.release();
            previewFrame.removeView(heldEditedPreview);
            heldEditedPreview = null;
        }

        private void releasePreview() {
            if (dismissed) discardHeldPreview();
            if (quoteCard != null) {
                quoteCard.animate().cancel();
                quoteCard.release();
                previewFrame.removeView(quoteCard);
                quoteCard = null;
            }
            if (bitmapPreview != null) {
                bitmapPreview.animate().cancel();
                bitmapPreview.release();
                previewFrame.removeView(bitmapPreview);
                bitmapPreview = null;
                previewBitmap = null;
            } else if (previewBitmap != null) {
                recycleBitmapLater(previewBitmap);
                previewBitmap = null;
            }
        }

        private ExportAction repeatGuard;
        private final Runnable unlockRepeatExport = this::unlockRepeatExport;

        private void unlockRepeatExport() {
            if (repeatGuard == null) return;
            repeatGuard = null;
            rootView.removeCallbacks(unlockRepeatExport);
            if (!dismissed) renderControls();
        }

        private void export(ExportAction action) {
            if (repeatGuard == action) return;
            if (actionsBusy || exporting || saving || dismissed || sheet.isDismissed() || !previewReady || quoteCard == null) {
                return;
            }
            if (!checkSourceProtection()) return;
            QuoteCardView card = quoteCard;
            int width = card.getWidth();
            int height = card.getHeight();
            if (width <= 0 || height <= 0) return;
            if (action == ExportAction.SAVE || action == ExportAction.SHARE) {
                repeatGuard = action;
                rootView.removeCallbacks(unlockRepeatExport);
                rootView.postDelayed(unlockRepeatExport, android.view.ViewConfiguration.getDoubleTapTimeout());
            }
            if (exportedFile != null && exportedFile.isFile()) {
                QuoteExportSize size = QuoteExportSize.forView(width, height, MAX_EXPORT_PIXELS);
                boolean document = shouldSendAsDocument(size.width, size.height);
                if (exportedWidth == size.width && exportedHeight == size.height
                        && exportedHasRoundedCorners == (action == ExportAction.SEND && document)) {
                    exportedAsDocument = document;
                    setBusy(true, action);
                    completeAction(action, exportedFile);
                    return;
                }
            }
            exporting = true;
            setBusy(true, action);
            int generation = ++exportGeneration;
            card.refreshMediaState();
            card.setStaticMediaActive(true);
            waitForExportMedia(
                    action,
                    card,
                    generation,
                    SystemClock.uptimeMillis() + MEDIA_EXPORT_SETTLE_TIMEOUT_MS
            );
        }

        private void waitForExportMedia(ExportAction action, QuoteCardView card,
                                        int generation, long deadline) {
            if (!isExportValid(generation) || quoteCard != card) return;
            if (card.hasPendingStaticPreviewMedia()
                    && SystemClock.uptimeMillis() < deadline) {
                card.postOnAnimation(() -> waitForExportMedia(action, card, generation, deadline));
                return;
            }
            if (card.isLayoutRequested()) {
                card.postOnAnimation(() -> render(action, card, generation));
            } else {
                render(action, card, generation);
            }
        }

        private void render(ExportAction action, QuoteCardView card, int generation) {
            if (!isExportValid(generation) || quoteCard != card || !checkSourceProtection()) return;
            int width = card.getWidth();
            int height = card.getHeight();
            if (width <= 0 || height <= 0) {
                exportFailed(generation);
                return;
            }
            QuoteExportSize size = QuoteExportSize.forView(width, height, bitmapPixelLimit());
            boolean document = shouldSendAsDocument(size.width, size.height);
            boolean rounded = action == ExportAction.SEND && document;
            if (size.streamed) {
                renderStrips(action, card, generation, width, height, size, document, rounded);
            } else {
                renderBitmap(action, card, generation, width, height, size, document, rounded);
            }
        }

        private long bitmapPixelLimit() {
            Runtime runtime = Runtime.getRuntime();
            long memoryClass = runtime.maxMemory();
            long processMemoryAvailable = Math.max(
                    0L,
                    memoryClass - (runtime.totalMemory() - runtime.freeMemory())
            );
            ActivityManager activityManager = (ActivityManager) activity.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo memoryInfo = new ActivityManager.MemoryInfo();
            if (activityManager != null) {
                activityManager.getMemoryInfo(memoryInfo);
            }
            boolean lowMemoryDevice = memoryClass <= 320L * 1024L * 1024L
                    || activityManager != null && activityManager.isLowRamDevice()
                    || memoryInfo.lowMemory;
            long basePixelLimit = lowMemoryDevice
                    ? LOW_MEMORY_EXPORT_PIXELS
                    : MAX_EXPORT_PIXELS;
            long processPixelBudget = Math.max(1_000_000L, processMemoryAvailable / 8L);
            return Math.min(basePixelLimit, processPixelBudget);
        }

        private void renderStrips(ExportAction action, QuoteCardView card, int generation,
                                  int width, int height, QuoteExportSize size,
                                  boolean document, boolean rounded) {
            QuoteStripEncoder.Painter frame = QuoteStripEncoder.singleFrame(size.width, size.height,
                    (canvas, top, rows) -> paintQuote(canvas, card, generation, width, height, size, rounded));
            writePng(action, generation, size, document, rounded, null, (canvas, top, rows) -> {
                checkExportFrame(card, generation, width, height);
                frame.paint(canvas, top, rows);
            });
        }

        private void renderBitmap(ExportAction action, QuoteCardView card, int generation,
                                  int width, int height, QuoteExportSize size,
                                  boolean document, boolean rounded) {
            EXPORT_QUEUE.postRunnable(() -> {
                if (isExportCancelled(generation)) return;
                Bitmap bitmap;
                try {
                    bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888);
                } catch (OutOfMemoryError error) {
                    renderStrips(action, card, generation, width, height, size, document, rounded);
                    return;
                } catch (Throwable error) {
                    FileLog.e(error);
                    AndroidUtilities.runOnUIThread(() -> exportFailed(generation));
                    return;
                }
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isExportValid(generation) || !checkSourceProtection()) {
                        bitmap.recycle();
                        return;
                    }
                    if (card.getWidth() != width || card.getHeight() != height) {
                        bitmap.recycle();
                        card.postOnAnimation(() -> render(action, card, generation));
                        return;
                    }
                    Canvas canvas = null;
                    try {
                        canvas = new Canvas(bitmap);
                        paintQuote(canvas, card, generation, width, height, size, rounded);
                    } catch (Throwable error) {
                        if (!(error instanceof CancellationException)) FileLog.e(error);
                        if (canvas != null) canvas.setBitmap(null);
                        bitmap.recycle();
                        exportFailed(generation);
                        return;
                    }
                    canvas.setBitmap(null);
                    writePng(action, generation, size, document, rounded, bitmap, null);
                });
            });
        }

        private void paintQuote(Canvas canvas, QuoteCardView card, int generation,
                                int width, int height, QuoteExportSize size, boolean rounded)
                throws IOException {
            checkExportFrame(card, generation, width, height);
            int save = canvas.save();
            try {
                canvas.scale(size.scale, size.scale);
                card.setDrawingToBitmap(true, !rounded);
                card.draw(canvas);
            } finally {
                canvas.restoreToCount(save);
                card.setDrawingToBitmap(false, false);
            }
        }

        private void checkExportFrame(QuoteCardView card, int generation, int width, int height) throws IOException {
            if (!isExportValid(generation) || quoteCard != card || !isSourceEligible()) {
                throw new CancellationException();
            }
            if (card.getWidth() != width || card.getHeight() != height) {
                throw new IOException("Quote layout changed while exporting");
            }
        }

        private void writePng(ExportAction action, int generation, QuoteExportSize size,
                              boolean document, boolean rounded, Bitmap bitmap,
                              QuoteStripEncoder.Painter painter) {
            EXPORT_QUEUE.postRunnable(() -> {
                File output = null;
                try {
                    if (isExportCancelled(generation)) return;
                    File directory = getCacheDirectory();
                    if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
                        throw new IOException("Unable to create quote cache directory");
                    }
                    output = File.createTempFile("quote_", ".png", directory);
                    if (painter != null) {
                        QuoteStripEncoder.write(output, size.width, size.height, QuoteExportSize.STRIP_ROWS,
                                painter, () -> isExportCancelled(generation));
                    } else {
                        QuoteStripEncoder.writeBitmap(output, bitmap, () -> isExportCancelled(generation));
                    }
                } catch (Throwable error) {
                    if (!(error instanceof CancellationException)) FileLog.e(error);
                    if (output != null) output.delete();
                    output = null;
                } finally {
                    if (bitmap != null) bitmap.recycle();
                }
                File result = output;
                AndroidUtilities.runOnUIThread(() -> {
                    if (!isExportValid(generation) || !checkSourceProtection()) {
                        if (result != null) EXPORT_QUEUE.postRunnable(result::delete);
                        return;
                    }
                    if (result == null) {
                        exportFailed(generation);
                        return;
                    }
                    scheduleCacheCleanup(result);
                    exportedFile = result;
                    exportedAsDocument = document;
                    exportedHasRoundedCorners = rounded;
                    exportedWidth = size.width;
                    exportedHeight = size.height;
                    exporting = false;
                    if (quoteCard != null) quoteCard.updateVisibleMediaState();
                    completeAction(action, result);
                });
            });
        }

        private boolean isExportCancelled(int generation) {
            return dismissed || generation != exportGeneration;
        }

        private boolean isExportValid(int generation) {
            return !isExportCancelled(generation)
                    && !sheet.isDismissed()
                    && !activity.isFinishing()
                    && !activity.isDestroyed();
        }

        private void cancelExport() {
            unlockRepeatExport();
            ++exportGeneration;
            exporting = false;
            if (quoteCard != null) quoteCard.updateVisibleMediaState();
            setBusy(false, null);
        }

        private void completeAction(ExportAction action, File file) {
            if (dismissed || sheet.isDismissed() || activity.isFinishing() || activity.isDestroyed()
                    || !checkSourceProtection()) return;
            if (action == ExportAction.SEND) {
                rootView.retirePrimary();
                sendRenderedQuote(chatActivity, file, exportedAsDocument);
                sheet.dismiss();
            } else if (action == ExportAction.SAVE) {
                renderControls();
                if (saving) return;
                saving = true;
                setBusy(true, ExportAction.SAVE);
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P
                        && activity.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    synchronized (LEGACY_SAVE_LOCK) {
                        if (pendingLegacySave != null) {
                            QuoteSheet previousSheet = pendingLegacySave.quoteSheet.get();
                            if (previousSheet != null) {
                                previousSheet.saving = false;
                                previousSheet.setBusy(false, null);
                            }
                        }
                        pendingLegacySave = new PendingLegacySave(this, file, exportGeneration);
                    }
                    try {
                        activity.requestPermissions(
                                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                                LEGACY_SAVE_PERMISSION_REQUEST
                        );
                    } catch (Throwable error) {
                        FileLog.e(error);
                        synchronized (LEGACY_SAVE_LOCK) {
                            pendingLegacySave = null;
                        }
                        saving = false;
                        setBusy(false, null);
                        showSheetStatus(R.string.NM_QC_Failed);
                    }
                    return;
                }
                saveToGallery(file, exportGeneration);
            } else {
                try {
                    Uri uri = FileProvider.getUriForFile(
                            activity,
                            ApplicationLoader.getApplicationId() + ".provider",
                            file
                    );
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("image/png");
                    intent.putExtra(Intent.EXTRA_STREAM, uri);
                    intent.setClipData(ClipData.newRawUri("quote", uri));
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(
                            intent,
                            LocaleController.getString(R.string.NM_QC_Create)
                    ));
                } catch (ActivityNotFoundException error) {
                    showSheetStatus(R.string.NoHandleAppInstalled);
                } catch (Throwable error) {
                    FileLog.e(error);
                    showSheetStatus(R.string.NM_QC_Failed);
                } finally {
                    setBusy(false, null);
                }
            }
        }

        private boolean shouldSendAsDocument(int width, int height) {
            if (width <= 0 || height <= width * MAX_INLINE_PHOTO_ASPECT_RATIO) {
                return false;
            }
            TLGen_Chat chat = chatActivity.getCurrentChat();
            return chat == null || ChatObject.canSendDocument(chat);
        }

        private boolean canPublishGallerySave(File file, int generation) {
            return saving && isExportValid(generation) && exportedFile == file && checkSourceProtection();
        }

        private void saveToGallery(File file, int generation) {
            EXPORT_QUEUE.postRunnable(() -> {
                if (isExportCancelled(generation)) return;
                StagedGallerySave item = StagedGallerySave.prepare(file);
                AndroidUtilities.runOnUIThread(() -> {
                    boolean published = false;
                    try {
                        if (!canPublishGallerySave(file, generation)) return;
                        if (item != null) {
                            item.publish();
                            published = true;
                        }
                    } catch (Throwable error) {
                        FileLog.e(error);
                    } finally {
                        if (!published && item != null) EXPORT_QUEUE.postRunnable(item::discard);
                    }
                    saving = false;
                    setBusy(false, null);
                    showSheetStatus(published ? R.string.NM_QC_Saved : R.string.NM_QC_Failed);
                });
            });
        }

        private void showSheetStatus(int stringId) {
            if (stringId != R.string.NM_QC_Saved) unlockRepeatExport();
            if (dismissed || sheet.isDismissed() || !rootView.isAttachedToWindow()
                    || activity.isFinishing() || activity.isDestroyed()) return;
            BulletinFactory factory = BulletinFactory.of(rootView.viewport, resourcesProvider);
            String text = stringId == R.string.NoHandleAppInstalled
                    ? LocaleController.formatString(stringId, "image/png") : LocaleController.getString(stringId);
            if (stringId == R.string.NM_QC_Saved) {
                factory.createSuccessBulletin(text, resourcesProvider).show();
            } else {
                factory.createErrorBulletin(text, resourcesProvider).show();
            }
        }

        private void exportFailed(int generation) {
            if (dismissed || generation != exportGeneration) return;
            exporting = false;
            if (quoteCard != null) {
                quoteCard.updateVisibleMediaState();
            }
            setBusy(false, null);
            showSheetStatus(R.string.NM_QC_Failed);
        }

        private boolean actionsBusy;
        private boolean exportFeedbackVisible;
        private ExportAction busyAction;
        private final Runnable revealExportFeedback = this::showExportFeedback;
        private boolean exportCancelEnabled;
        private final Runnable enableExportCancel = this::enableExportCancel;

        private void enableExportCancel() {
            if (dismissed || sheet.isDismissed() || !actionsBusy || !exporting) return;
            exportCancelEnabled = true;
            renderControls();
        }

        private void showExportFeedback() {
            if (dismissed || sheet.isDismissed() || !actionsBusy) return;
            exportFeedbackVisible = true;
            renderControls();
        }

        private void setBusy(boolean busy, ExportAction action) {
            if (dismissed || sheet.isDismissed() || actionsBusy == busy && busyAction == action) return;
            rootView.removeCallbacks(enableExportCancel);
            boolean primaryStartedExport = action == ExportAction.SEND || action == ExportAction.SHARE && !canSendHere;
            exportCancelEnabled = busy && !primaryStartedExport;
            if (busy && primaryStartedExport && exporting) {
                rootView.postDelayed(enableExportCancel, android.view.ViewConfiguration.getDoubleTapTimeout());
            }
            if (actionsBusy != busy) {
                if (busy && action == ExportAction.SAVE) {
                    rootView.postDelayed(revealExportFeedback, EXPORT_FEEDBACK_DELAY_MS);
                } else {
                    rootView.removeCallbacks(revealExportFeedback);
                    exportFeedbackVisible = busy;
                }
            }
            actionsBusy = busy;
            busyAction = action;
            renderControls();
        }
    }

    private static final class PrivacyChrome extends FrameLayout {
        PrivacyChrome(View original, Theme.ResourcesProvider theme, int count) {
            super(original.getContext());
            setBackgroundColor(Theme.getColor(Theme.key_dialogBackgroundGray, theme));
            setLayoutDirection(original.getLayoutDirection());
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
            ArrayList<String> captions = new ArrayList<>();
            for (int id : new int[]{R.string.NM_SettingsWholeQuote, R.string.NM_SettingsQuoteMessages,
                    R.string.NM_Quote_HideAvatars, R.string.NM_Quote_HideDates, R.string.NM_Quote_HideReplies,
                    R.string.NM_Quote_MaskMessage, R.string.NM_Quote_SelectHint, R.string.NM_Quote_MaskSelection}) {
                captions.add(LocaleController.getString(id));
            }
            for (int i = 0; i < count; i++) captions.add(LocaleController.formatString(R.string.NM_Quote_Message, i + 1));
            ViewGroup pages = (ViewGroup) original;
            for (int i = 0; i < pages.getChildCount(); i++) {
                View page = pages.getChildAt(i);
                copyChrome(this, page, page.getLeft(), page.getTop(), pages.getHeight(), captions, theme);
            }
        }

        private void copyChrome(FrameLayout parent, View source, int x, int y, int viewportHeight, List<String> captions,
                Theme.ResourcesProvider theme) {
            if (source.getVisibility() != VISIBLE || y >= viewportHeight || y + source.getHeight() <= 0) return;
            View item = null;
            boolean layer = source instanceof ScrollView || source instanceof ViewGroup
                    && (source.getClipBounds() != null || source.getAlpha() != 1f);
            if (layer) {
                item = new FrameLayout(getContext());
                if (source instanceof ScrollView) item.setBackgroundColor(Theme.getColor(Theme.key_dialogBackgroundGray, theme));
                item.setClipBounds(source.getClipBounds());
            }
            if (source instanceof ViewGroup && source.getClipToOutline()) {
                if (item == null) item = new View(getContext());
                item.setBackground(Theme.createRoundRectDrawable(AndroidUtilities.dp(16),
                        Theme.getColor(Theme.key_dialogBackground, theme)));
                item.setClipToOutline(true);
            } else if (source instanceof org.telegram.ui.Components.Switch) {
                org.telegram.ui.Components.Switch indicator = new org.telegram.ui.Components.Switch(getContext(), theme);
                indicator.setColors(Theme.key_switchTrack, Theme.key_switchTrackChecked,
                        Theme.key_windowBackgroundWhite, Theme.key_windowBackgroundWhite);
                indicator.setChecked(((org.telegram.ui.Components.Switch) source).isChecked(), false);
                item = indicator;
            } else if (source.getClass() == android.widget.TextView.class || source.getClass() == android.widget.Button.class) {
                android.widget.TextView label = (android.widget.TextView) source;
                for (String caption : captions) {
                    if (!TextUtils.equals(caption, label.getText())) continue;
                    android.widget.TextView copy = new android.widget.TextView(getContext());
                    copy.setText(caption);
                    copy.setTextColor(label.getCurrentTextColor());
                    copy.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, label.getTextSize());
                    copy.setTypeface(label.getTypeface());
                    copy.setGravity(label.getGravity());
                    copy.setPadding(label.getPaddingLeft(), label.getPaddingTop(), label.getPaddingRight(), label.getPaddingBottom());
                    item = copy;
                    break;
                }
            }
            if (item != null) {
                FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(source.getWidth(), source.getHeight(),
                        Gravity.TOP | Gravity.LEFT);
                params.leftMargin = x;
                params.topMargin = y;
                item.setAlpha(source.getAlpha());
                item.setTranslationX(source.getTranslationX());
                item.setTranslationY(source.getTranslationY());
                parent.addView(item, params);
                if (layer) {
                    parent = (FrameLayout) item;
                    viewportHeight -= y;
                    x = y = 0;
                }
            }
            if (source instanceof ViewGroup) {
                ViewGroup group = (ViewGroup) source;
                for (int i = 0; i < group.getChildCount(); i++) {
                    View child = group.getChildAt(i);
                    copyChrome(parent, child, x + child.getLeft() - group.getScrollX(),
                            y + child.getTop() - group.getScrollY(), viewportHeight, captions, theme);
                }
            }
        }
    }

    private static final class QuoteBitmapPreviewView extends View {
        private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final RectF destination = new RectF();
        private Bitmap bitmap;

        QuoteBitmapPreviewView(Context context, Bitmap bitmap) {
            super(context);
            this.bitmap = bitmap;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Bitmap current = bitmap;
            if (current == null || current.isRecycled() || getWidth() <= 0 || getHeight() <= 0) return;
            destination.set(0, 0, getWidth(), getHeight());
            canvas.drawBitmap(current, null, destination, bitmapPaint);
        }

        void release() {
            bitmap = null;
            invalidate();
        }
    }

    private static final class QuoteCardView extends LinearLayout {
        private static final EntityView.EntityViewDelegate INERT_ENTITY_DELEGATE = new EntityView.EntityViewDelegate() {
            @Override
            public boolean onEntitySelected(EntityView entityView) {
                return false;
            }

            @Override
            public boolean onEntityLongClicked(EntityView entityView) {
                return false;
            }

            @Override
            public boolean allowInteraction(EntityView entityView) {
                return false;
            }

            @Override
            public int[] getCenterLocation(EntityView entityView) {
                return new int[]{0, 0};
            }

            @Override
            public void getTransformedTouch(float x, float y, float[] output) {
                if (output == null) return;
                if (output.length > 0) output[0] = x;
                if (output.length > 1) output[1] = y;
            }

            @Override
            public float getCropRotation() {
                return 0f;
            }
        };

        private final Path clipPath = new Path();
        private final Rect visibleRect = new Rect();
        private final int[] childLocation = new int[2];
        private final RectF bounds = new RectF();
        private final RectF borderBounds = new RectF();
        private final Paint overlayPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean singleMessageQuote;
        private final int mediaPixelsPerRow;
        private float cornerRadius = AndroidUtilities.dpf2(24);
        private final Drawable wallpaper;
        private final Theme.ResourcesProvider resourcesProvider;
        private final int wallpaperColor;
        private final int currentAccount;
        private final QuotePrivacy privacy;
        private final android.util.SparseArray<WeakReference<MessageObject>> checkedReplies = new android.util.SparseArray<>();
        private final ArrayList<ArrayList<MessageObject>> pendingSegments = new ArrayList<>();
        private final IdentityHashMap<TLRPC.Message, TLRPC.Message> nativeCopySources = new IdentityHashMap<>();
        private final boolean[] joinedToPrevious;
        private final int[][] segmentIndices;
        private final ArrayList<MessageEntityView> entities = new ArrayList<>();
        private final boolean requiresLivePreview;
        private ImageReceiver headerAvatarReceiver;
        private int nextSegment;
        private boolean drawingToBitmap;
        private boolean bypassOuterRoundingForBitmap;
        private boolean telegramMediaPreview;
        private boolean released;

        QuoteCardView(
                Context context,
                ChatActivity chatActivity,
                ArrayList<MessageObject> messages,
                String[] bodies,
                QuotePrivacy privacy
        ) {
            super(context);
            this.privacy = privacy;
            joinedToPrevious = privacy.hides(QuotePrivacy.AVATARS) ? new boolean[messages.size()] : null;
            boolean live = privacy.isEdited();
            long previousGroup = 0;
            ArrayList<MessageObject> segment = null;
            for (int i = 0; i < messages.size(); i++) {
                MessageObject source = messages.get(i);
                MessageObject display = prepareMessage(source, i, bodies);
                MessageObject reply = prepareReply(messages, i, bodies, display);
                live |= messageNeedsLivePreview(source) || messageNeedsLivePreview(reply);
                MessageObject previous = i == 0 ? null : messages.get(i - 1);
                if (joinedToPrevious != null && previous != null) {
                    boolean splitAlbum = source.getGroupIdForUse() != 0
                            && (privacy.isWholeMessageMasked(i) || privacy.isWholeMessageMasked(i - 1));
                    joinedToPrevious[i] = !splitAlbum && QuotePrivacyText.sameQuoteTurn(previous, source, privacy);
                }
                long group = source.getGroupIdForUse();
                TLRPC.Message mediaOwner = nativeCopySources.get(display.messageOwner);
                if (mediaOwner == null) mediaOwner = display.messageOwner;
                boolean albumMedia = mediaOwner.media instanceof TLRPC.TL_messageMediaPhoto
                        || mediaOwner.media instanceof TLRPC.TL_messageMediaDocument;
                boolean standalone = group != 0 && (!albumMedia || privacy.isWholeMessageMasked(i));
                if (segment == null || standalone || group != previousGroup
                        || group != 0 && (previous.currentAccount != source.currentAccount
                            || dialogId(previous.messageOwner) != dialogId(source.messageOwner))) {
                    segment = new ArrayList<>();
                    pendingSegments.add(segment);
                }
                display.messageOwner.grouped_id = standalone || group == 0 ? 0
                        : privacy.hides(QuotePrivacy.AVATARS) ? pendingSegments.size() : group;
                segment.add(display);
                previousGroup = group;
                if (standalone) segment = null;
            }
            requiresLivePreview = live;
            segmentIndices = new int[pendingSegments.size()][];
            int index = 0;
            for (int i = 0; i < segmentIndices.length; i++) {
                ArrayList<MessageObject> members = pendingSegments.get(i);
                if (members.size() == 1) members.get(0).messageOwner.grouped_id = 0;
                int[] indices = new int[members.size()];
                for (int j = 0; j < indices.length; j++) indices[j] = index++;
                segmentIndices[i] = indices;
            }
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER_HORIZONTAL);
            setLayoutDirection(LocaleController.isRTL ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
            setWillNotDraw(false);
            setClipChildren(false);
            setClipToPadding(false);
            setPadding(
                    AndroidUtilities.dp(14),
                    AndroidUtilities.dp(14),
                    AndroidUtilities.dp(14),
                    AndroidUtilities.dp(16)
            );

            resourcesProvider = chatActivity.getResourceProvider();
            currentAccount = chatActivity.getCurrentAccount();
            singleMessageQuote = messages.size() == 1;
            mediaPixelsPerRow = (int) (LOW_MEMORY_EXPORT_PIXELS / messages.size());
            Drawable source = null;
            if (resourcesProvider instanceof MessagePreviewView.ResourcesDelegate) {
                source = ((MessagePreviewView.ResourcesDelegate) resourcesProvider).getWallpaperDrawable();
            }
            Drawable clonedWallpaper = cloneDrawable(source);
            if (clonedWallpaper == null) {
                clonedWallpaper = cloneDrawable(Theme.getCachedWallpaperNonBlocking());
            }
            wallpaper = clonedWallpaper;
            boolean dark = resourcesProvider != null
                    ? resourcesProvider.isDark()
                    : Theme.isCurrentThemeDark();
            wallpaperColor = resolveWallpaperColor(wallpaper, resourcesProvider, dark);
            int bubbleColor = Theme.getColor(Theme.key_chat_serviceBackground, resourcesProvider);
            int shadowColor = Theme.getColor(Theme.key_chat_serviceText, resourcesProvider);
            Theme.ThemeInfo activeTheme = Theme.getActiveTheme();
            boolean darkMonet = dark && activeTheme != null && activeTheme.isMonet();
            int previewSurfaceColor = darkMonet
                    ? Theme.getColor(Theme.key_buttonNeutral, resourcesProvider)
                    : bubbleColor;
            overlayPaint.setColor(ColorUtils.setAlphaComponent(
                    previewSurfaceColor,
                    darkMonet ? 72 : dark ? 24 : 14
            ));
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(AndroidUtilities.dpf2(1));
            borderPaint.setColor(ColorUtils.setAlphaComponent(
                    shadowColor,
                    darkMonet ? 112 : dark ? 92 : 58
            ));

            addHeader(chatActivity, messages);
        }

        boolean buildNextSegment() {
            if (released || isBuildComplete()) return false;
            ArrayList<MessageObject> segment = pendingSegments.get(nextSegment++);
            int[] indices = segmentIndices[nextSegment - 1];
            addMessageEntity(segment, indices, nextSegment < pendingSegments.size());
            if (!isBuildComplete()) return true;
            discardBuildInputs();
            return false;
        }

        private void discardBuildInputs() {
            nativeCopySources.clear();
            for (ArrayList<MessageObject> segment : pendingSegments) segment.clear();
        }

        boolean isBuildComplete() {
            return nextSegment >= pendingSegments.size();
        }

        int findAnchor(int relativeY) {
            int result = -1;
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                if (entity.getTop() > relativeY) break;
                result = segmentIndices[i][0];
                int best = Integer.MIN_VALUE;
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View cell = entity.listView.getChildAt(j);
                    int index = innerIndex(i, entity, cell);
                    if (index < 0) continue;
                    int top = cellTop(cell);
                    if (top <= relativeY && (top > best || top == best && index < result)) {
                        best = top;
                        result = index;
                    }
                }
                if (entity.getBottom() > relativeY) break;
            }
            return result;
        }

        int anchorTop(int index) {
            if (index < 0) return 0;
            for (int i = 0; i < entities.size(); i++) {
                int[] members = segmentIndices[i];
                if (index < members[0] || index > members[members.length - 1]) continue;
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View cell = entity.listView.getChildAt(j);
                    if (innerIndex(i, entity, cell) == index) return cellTop(cell);
                }
                return entity.getTop();
            }
            return 0;
        }

        private int innerIndex(int segment, MessageEntityView entity, View cell) {
            int position = entity.listView.getChildAdapterPosition(cell);
            int[] members = segmentIndices[segment];
            if (position < 0 || position >= members.length) return -1;
            return members[members.length - 1 - position];
        }

        private int cellTop(View cell) {
            visibleRect.set(0, 0, cell.getWidth(), cell.getHeight());
            offsetDescendantRectToMyCoords(cell, visibleRect);
            return visibleRect.top;
        }

        boolean hasPrivacyEdits() {
            return privacy.isEdited();
        }

        boolean hasEligibleReplies(List<MessageObject> sheetMessages) {
            for (int i = 0; i < checkedReplies.size(); i++) {
                int index = checkedReplies.keyAt(i);
                MessageObject reply = checkedReplies.valueAt(i).get();
                if (reply == null || index >= sheetMessages.size() || selectedOrLoadedReply(sheetMessages, sheetMessages.get(index)) != reply) return false;
            }
            return true;
        }

        private MessageObject prepareMessage(MessageObject source, int index, String[] bodies) {
            TLRPC.Message owner = source.messageOwner;
            if (privacy.hides(QuotePrivacy.AVATARS) || privacy.hides(QuotePrivacy.DATES)
                    || index >= 0 && (privacy.isMasked(index) || owner.rich_message != null && bodies[index].indexOf('█') >= 0)
                    || privacy.hides(QuotePrivacy.REPLIES) && owner.action != null && owner.reply_to != null
                    || !(owner instanceof TLRPC.TL_message || owner instanceof TLRPC.TL_messageService)
                    || owner.action != null && owner.action.photo != null
                    || owner.media != null && (owner.media.storyItem != null || source.hasMediaSpoilers())
                    || owner.media instanceof TLRPC.TL_messageMediaPoll
                    || !QuotePrivacyText.validTextEntities(owner.message, owner.entities, false)) {
                return QuoteDisplayMessage.build(source, index, bodies, privacy);
            }
            TLRPC.TL_message input = new TLRPC.TL_message();
            input.id = owner.id;
            nativeCopySources.put(input, owner);
            MessageObject display = new MessageObject(source.currentAccount, input, "", null, null,
                    false, false, false, false);
            display.applyMediaExistanceFlags(source.getMediaExistanceFlags());
            display.scheduled = source.scheduled;
            display.localSupergroup = source.localSupergroup;
            display.pathThumb = source.pathThumb;
            display.putInDownloadsStore = source.putInDownloadsStore;
            return display;
        }

        private MessageObject prepareReply(ArrayList<MessageObject> messages, int index, String[] bodies,
                                           MessageObject display) {
            if (privacy.hides(QuotePrivacy.REPLIES) || privacy.isWholeMessageMasked(index)) return null;
            MessageObject source = messages.get(index);
            TLRPC.MessageReplyHeader header = source.messageOwner.reply_to;
            if (header == null) return null;
            MessageObject reply = selectedOrLoadedReply(messages, source);
            if (!QuotePrivacyText.showReply(header, reply)) return null;
            TLRPC.Message owner = display.messageOwner;
            owner.flags |= TLRPC.MESSAGE_FLAG_REPLY;
            owner.reply_to = neutralReplyHeader(header.story_id != 0);
            if (reply == null || header.story_id != 0) return null;

            int targetIndex = QuotePrivacyText.selectedReplyIndex(messages, reply);
            MessageObject target = targetIndex < 0 ? reply : messages.get(targetIndex);
            boolean hideDates = privacy.hides(QuotePrivacy.DATES);
            String body = QuotePrivacyText.body(target, privacy.hiddenFields());
            boolean wholeMask = targetIndex >= 0 && privacy.isWholeMessageMasked(targetIndex);
            boolean explicitExcerpt = !TextUtils.isEmpty(header.quote_text);
            boolean matchingTarget = target == reply || TextUtils.equals(target.messageOwner.message, reply.messageOwner.message)
                    && body.equals(QuotePrivacyText.body(reply, privacy.hiddenFields()));
            if (!matchingTarget && !wholeMask && !explicitExcerpt) return null;
            if (targetIndex >= 0 && (body.length() != bodies[targetIndex].length()
                    || !QuotePrivacyText.body(target).equals(bodies[targetIndex]))) return null;
            MessageObject visible = target.messageOwner.rich_message == null ? prepareMessage(target, targetIndex, bodies)
                    : QuoteDisplayMessage.build(target, targetIndex, bodies, privacy);
            TLRPC.TL_messageReplyHeader clean = new TLRPC.TL_messageReplyHeader();
            clean.reply_to_msg_id = visible.getId();
            clean.flags = TLObject.FLAG_4;
            if (!privacy.hides(QuotePrivacy.AVATARS)) {
                clean.reply_to_peer_id = QuoteDateCopy.peer(header.reply_to_peer_id);
                if (clean.reply_to_peer_id != null) clean.flags |= TLObject.FLAG_0;
            }
            if (!wholeMask && explicitExcerpt) {
                if (!QuotePrivacyText.validTextEntities(header.quote_text, header.quote_entities, true)
                        || !QuotePrivacyText.validTextEntities(target.messageOwner.message, target.messageOwner.entities, true)
                        || target != reply && !QuotePrivacyText.validTextEntities(reply.messageOwner.message, reply.messageOwner.entities, true)) {
                    return null;
                }
                int offset = QuotePrivacyText.replyExcerptStart(header, QuotePrivacyText.excerptSource(target));
                if (targetIndex >= 0) body = privacy.displayText(targetIndex, body, "");
                String excerpt = QuotePrivacyText.replyExcerpt(header, body, offset);
                if (target != reply) {
                    int loadedOffset = QuotePrivacyText.replyExcerptStart(header, QuotePrivacyText.excerptSource(reply));
                    excerpt = QuotePrivacyText.commonSafeText(excerpt, QuotePrivacyText.replyExcerpt(
                            header, QuotePrivacyText.body(reply, privacy.hiddenFields()), loadedOffset));
                }
                if (header.quote_rich != null && !header.quote_rich.isEmpty()) {
                    excerpt = QuotePrivacyText.commonSafeText(excerpt, QuoteRichMessage.excerpt(header, privacy.hiddenFields()));
                }
                if (excerpt.isEmpty()) return null;
                excerpt = QuotePrivacyText.redactEntities(excerpt, header.quote_entities, hideDates);
                clean.quote_text = QuoteDisplayMessage.fixedMaskText(excerpt);
                while (offset > 0 && body.charAt(offset) == '█' && body.charAt(offset - 1) == '█') offset--;
                clean.quote_offset = QuoteDisplayMessage.fixedMaskText(body.substring(0, offset)).length();
                clean.flags |= TLObject.FLAG_6 | TLObject.FLAG_10;
                clean.quote = header.quote;
                if (privacy.hides(QuotePrivacy.AVATARS)) setNeutralReplySender(clean);
            } else if (!wholeMask && header.poll_option != null) {
                clean.poll_option = QuoteDisplayMessage.replyPollOption(target, visible, header.poll_option);
                if (clean.poll_option == null) return null;
                clean.flags |= TLObject.FLAG_12;
            }
            owner.reply_to = clean;
            checkedReplies.put(index, new WeakReference<>(reply));
            if (!matchingTarget && !wholeMask) {
                setNeutralReplySender(clean);
                return null;
            }
            visible.messageOwner.grouped_id = 0;
            owner.replyMessage = visible.messageOwner;
            return target;
        }

        private static TLRPC.MessageReplyHeader neutralReplyHeader(boolean story) {
            TLRPC.TL_messageReplyHeader header = new TLRPC.TL_messageReplyHeader();
            header.reply_to_msg_id = -1;
            header.quote_text = LocaleController.getString(story ? R.string.Story : R.string.EventLogOriginalMessages);
            header.flags = TLObject.FLAG_4 | TLObject.FLAG_6;
            setNeutralReplySender(header);
            return header;
        }

        private static void setNeutralReplySender(TLRPC.MessageReplyHeader header) {
            header.reply_from = new TLGen_MessageFwdHeader_messageFwdHeader();
            header.reply_from.from_name = "";
            header.reply_from.flags = TLObject.FLAG_5;
            header.flags |= TLObject.FLAG_5;
        }

        private void addHeader(ChatActivity chatActivity, ArrayList<MessageObject> entries) {
            boolean hideDate = privacy.hides(QuotePrivacy.DATES);
            headerAvatarReceiver = QuoteAttributionHeader.addTo(this, chatActivity, resourcesProvider, wallpaperColor,
                    privacy.hides(QuotePrivacy.AVATARS), hideDate,
                    hideDate ? null : formatQuoteDate(entries.get(0)));
        }

        private static String formatQuoteDate(MessageObject message) {
            int timestamp = message.messageOwner.date;
            if (message.scheduled && timestamp == SCHEDULE_WHEN_ONLINE) {
                return LocaleController.getString(R.string.MessageScheduledUntilOnline);
            }
            Calendar today = Calendar.getInstance();
            Calendar messageDate = Calendar.getInstance();
            messageDate.setTimeInMillis(timestamp * 1000L);
            if (isSameDay(today, messageDate)) {
                return capitalizeQuoteDate(LocaleController.getString(R.string.ShortToday));
            }
            today.add(Calendar.DAY_OF_YEAR, -1);
            if (isSameDay(today, messageDate)) {
                return capitalizeQuoteDate(LocaleController.getString(R.string.Yesterday));
            }
            return LocaleController.formatDateChat(timestamp);
        }

        private static String capitalizeQuoteDate(String value) {
            if (value == null || value.isEmpty()) return value;
            int firstCodePointEnd = value.offsetByCodePoints(0, 1);
            Locale locale = LocaleController.getInstance().getCurrentLocale();
            if (locale == null) locale = Locale.getDefault();
            return value.substring(0, firstCodePointEnd).toUpperCase(locale)
                    + value.substring(firstCodePointEnd);
        }

        private static boolean isSameDay(Calendar first, Calendar second) {
            return first.get(Calendar.ERA) == second.get(Calendar.ERA)
                    && first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                    && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
        }

        private void addMessageEntity(
                ArrayList<MessageObject> display,
                int[] indices,
                boolean addBottomGap
        ) {
            MessageEntityView entity = new MessageEntityView(
                    getContext(),
                    new PointF(0, 0),
                    display,
                    null,
                    false,
                    null,
                    true
            ) {
                @Override
                protected void updatePosition() {
                }

                @Override
                public boolean drawForBitmap() {
                    return drawingToBitmap;
                }

                @Override
                public TLRPC.Message copyMessage(TLRPC.Message owner) {
                    TLRPC.Message source = nativeCopySources.remove(owner);
                    TLRPC.Message copy = owner;
                    if (source != null) {
                        copy = super.copyMessage(source);
                        detachNativeText(copy);
                        copy.replyStory = null;
                        copy.reply_to = owner.reply_to;
                        copy.grouped_id = owner.grouped_id;
                        if (copy.reply_to == null) copy.flags &= ~TLRPC.MESSAGE_FLAG_REPLY;
                        else copy.flags |= TLRPC.MESSAGE_FLAG_REPLY;
                    }
                    copy.flags = TLObject.setFlag(copy.flags, TLObject.FLAG_17, copy.grouped_id != 0);
                    copy.replyMessage = owner.replyMessage == null ? null : copyMessage(owner.replyMessage);
                    return copy;
                }
            };
            if (joinedToPrevious != null) {
                boolean[] nearTop = new boolean[indices.length];
                boolean[] nearBottom = new boolean[indices.length];
                for (int i = 0; i < indices.length; i++) {
                    int index = indices[i];
                    nearTop[i] = joinedToPrevious[index];
                    nearBottom[i] = index + 1 < joinedToPrevious.length && joinedToPrevious[index + 1];
                }
                entity.setAnonymousQuoteTurns(nearTop, nearBottom);
            }
            for (int i = 0; i < display.size(); i++) {
                MessageObject copy = entity.messageObjects.get(i);
                TLRPC.MessageReplyHeader header = copy.messageOwner.reply_to;
                if (header != null && (joinedToPrevious != null
                        || header.reply_from != null && "".equals(header.reply_from.from_name))) {
                    copy.customReplyName = "";
                }
                if (display.get(i).isOutOwnerCached != null) copy.isOutOwnerCached = display.get(i).isOutOwnerCached;
                copy.scheduled = display.get(i).scheduled;
                copy.localSupergroup = display.get(i).localSupergroup;
                if (privacy.hides(QuotePrivacy.DATES)) {
                    copy.notime = true;
                    if (copy.replyMessageObject != null) copy.replyMessageObject.notime = true;
                }
            }
            entity.setDelegate(INERT_ENTITY_DELEGATE);
            entity.setStaticPresentation(currentAccount, resourcesProvider);
            entity.setQuoteMediaResolution(QuoteExportSize.TARGET_WIDTH, mediaPixelsPerRow);
            entities.add(entity);

            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            params.gravity = Gravity.CENTER_HORIZONTAL;
            params.setMargins(0, 0, 0, addBottomGap ? AndroidUtilities.dp(2) : 0);
            addView(entity, params);
        }

        private static void detachNativeText(TLRPC.Message copy) {
            copy.entities = copyEntities(copy.entities);
            copy.params = copy.params == null ? null : new HashMap<>(copy.params);
            copy.translatedText = copyText(copy.translatedText);
            copy.summaryText = copyText(copy.summaryText);
            copy.translatedSummaryText = copyText(copy.translatedSummaryText);
        }

        private static TLRPC.TL_textWithEntities copyText(TLRPC.TL_textWithEntities source) {
            if (source == null) return null;
            TLRPC.TL_textWithEntities copy = new TLRPC.TL_textWithEntities();
            copy.text = source.text;
            copy.entities = copyEntities(source.entities);
            return copy;
        }

        private static ArrayList<TLRPC.MessageEntity> copyEntities(ArrayList<TLRPC.MessageEntity> source) {
            if (source == null) return new ArrayList<>();
            ArrayList<TLRPC.MessageEntity> copies = new ArrayList<>(source.size());
            for (TLRPC.MessageEntity entity : source) {
                if (entity == null) continue;
                TLRPC.MessageEntity copy;
                if (entity instanceof TLRPC.TL_messageEntityBlockquote) {
                    copy = new TLRPC.TL_messageEntityBlockquote();
                    copy.collapsed = entity.collapsed;
                } else if (entity instanceof TLRPC.TL_messageEntityFormattedDate) {
                    TLRPC.TL_messageEntityFormattedDate date = (TLRPC.TL_messageEntityFormattedDate) entity;
                    TLRPC.TL_messageEntityFormattedDate clonedDate = new TLRPC.TL_messageEntityFormattedDate();
                    clonedDate.date = date.date;
                    clonedDate.relative = date.relative;
                    clonedDate.short_time = date.short_time;
                    clonedDate.long_time = date.long_time;
                    clonedDate.short_date = date.short_date;
                    clonedDate.long_date = date.long_date;
                    clonedDate.day_of_week = date.day_of_week;
                    copy = clonedDate;
                } else {
                    copy = TLObject.deepCopy(entity, TLRPC.MessageEntity::TLdeserialize);
                }
                if (copy != null) {
                    copy.offset = entity.offset;
                    copy.length = entity.length;
                    copy.flags = entity.flags;
                    copies.add(copy);
                }
            }
            return copies;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST
                    && MeasureSpec.getSize(widthMeasureSpec) > 0) {
                widthMeasureSpec = MeasureSpec.makeMeasureSpec(
                        MeasureSpec.getSize(widthMeasureSpec),
                        MeasureSpec.EXACTLY
                );
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }

        void refreshMediaState() {
            if (released) return;
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (child instanceof ChatMessageCell) {
                        ChatMessageCell cell = (ChatMessageCell) child;
                        cell.setForceDrawVideoThumbnail(true);
                        cell.setFullyDraw(true);
                        cell.shouldCheckVisibleOnScreen = true;
                    }
                }
            }
            if (getVisibility() == View.VISIBLE) {
                updateVisibleMediaState();
            } else {
                setStaticMediaActive(true);
            }
        }

        boolean hasPendingStaticPreviewMedia() {
            if (released) return false;
            if (isPendingHeaderAvatar(headerAvatarReceiver)) return true;
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                if (!entity.isStaticPresentationReady()) {
                    return true;
                }
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (child instanceof ChatMessageCell
                            && ((ChatMessageCell) child).hasPendingStaticPreviewMedia()) {
                        return true;
                    }
                    if (child instanceof ChatActionCell
                            && ((ChatActionCell) child).hasPendingStaticPreviewMedia()) {
                        return true;
                    }
                }
            }
            return false;
        }

        boolean isPresentationReady() {
            if (released || !isAttachedToWindow() || !isBuildComplete()
                    || entities.size() != pendingSegments.size()) {
                return false;
            }
            for (int i = 0; i < entities.size(); i++) {
                if (!entities.get(i).isStaticPresentationReady()) return false;
            }
            return getMeasuredWidth() > 0 && getMeasuredHeight() > 0;
        }

        boolean requiresLivePreview() {
            return requiresLivePreview;
        }

        private static boolean isPendingHeaderAvatar(ImageReceiver receiver) {
            if (receiver == null) return false;
            boolean hasRemoteTarget = receiver.getImageKey() != null
                    || receiver.getMediaKey() != null
                    || receiver.getThumbKey() != null
                    || receiver.getImageLocation() != null
                    || receiver.getMediaLocation() != null
                    || receiver.getThumbLocation() != null;
            return (receiver.hasPendingImageRequest() || hasRemoteTarget)
                    && receiver.getBitmap() == null
                    && !receiver.hasNotThumbOrOnlyStaticThumb();
        }

        private static boolean messageNeedsLivePreview(MessageObject message) {
            if (message == null) return false;
            if (message.type != MessageObject.TYPE_TEXT) return true;
            if (message.photoThumbs != null && !message.photoThumbs.isEmpty()) return true;
            if (hasAnimatedEmojiSpans(message.messageText)
                    || hasAnimatedEmojiSpans(message.caption)) {
                return true;
            }
            TLRPC.Message owner = message.messageOwner;
            if (owner == null) return true;
            TLRPC.MessageMedia media = MessageObject.getMedia(owner);
            if (media != null && !(media instanceof TLRPC.TL_messageMediaEmpty)) return true;
            if (owner.entities != null) {
                for (int i = 0; i < owner.entities.size(); i++) {
                    TLRPC.MessageEntity entity = owner.entities.get(i);
                    if (entity instanceof TLRPC.TL_messageEntityCustomEmoji
                            || entity instanceof TLRPC.TL_messageEntityTextUrl
                            && entity.url != null
                            && entity.url.startsWith("tg://emoji?id=")) {
                        return true;
                    }
                }
            }
            if (owner.reactions != null
                    && owner.reactions.results != null
                    && !owner.reactions.results.isEmpty()) {
                return true;
            }
            return false;
        }

        private static boolean hasAnimatedEmojiSpans(CharSequence text) {
            if (!(text instanceof Spanned) || text.length() == 0) return false;
            return ((Spanned) text).getSpans(
                    0,
                    text.length(),
                    AnimatedEmojiSpan.class
            ).length > 0;
        }

        void setStaticMediaActive(boolean active) {
            if (released) return;
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (!(child instanceof ChatMessageCell)) continue;
                    ChatMessageCell cell = (ChatMessageCell) child;
                    cell.shouldCheckVisibleOnScreen = true;
                    cell.setVisibleOnScreen(active, 0, 0);
                }
            }
        }

        void setPreviewSnapshotMode(boolean value) {
            if (released) return;
            if (value) {
                prepareStaticPreviewMediaForBitmap();
            }
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (!(child instanceof ChatMessageCell)) continue;
                    ChatMessageCell cell = (ChatMessageCell) child;
                    cell.shouldCheckVisibleOnScreen = !value;
                    if (value) {
                        cell.setVisibleOnScreen(true, 0, 0);
                    }
                }
            }
            if (!value && getVisibility() == View.VISIBLE) {
                updateVisibleMediaState();
            }
        }

        void setDrawingToBitmap(boolean value, boolean bypassOuterRounding) {
            if (released) return;
            drawingToBitmap = value;
            bypassOuterRoundingForBitmap = value && bypassOuterRounding;
            if (value) {
                prepareStaticPreviewMediaForBitmap();
                setLayerType(View.LAYER_TYPE_NONE, null);
            }
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                entity.prepareToDraw(value);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (child instanceof ChatMessageCell) {
                        ChatMessageCell cell = (ChatMessageCell) child;
                        cell.shouldCheckVisibleOnScreen = !value;
                        if (value) {
                            cell.setVisibleOnScreen(true, 0, 0);
                        }
                    }
                }
            }
            if (!value) {
                updateVisibleMediaState();
            }
        }

        private void prepareStaticPreviewMediaForBitmap() {
            if (headerAvatarReceiver != null && headerAvatarReceiver.getDrawable() != null) {
                headerAvatarReceiver.setCurrentAlpha(1f);
            }
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (child instanceof ChatMessageCell) {
                        ((ChatMessageCell) child).prepareStaticPreviewMediaForBitmap();
                    } else if (child instanceof ChatActionCell) {
                        ((ChatActionCell) child).prepareStaticPreviewMediaForBitmap();
                    }
                }
            }
        }

        void updateVisibleMediaState() {
            if (released || drawingToBitmap || !isAttachedToWindow()) return;
            for (int i = 0; i < entities.size(); i++) {
                MessageEntityView entity = entities.get(i);
                for (int j = 0; j < entity.listView.getChildCount(); j++) {
                    View child = entity.listView.getChildAt(j);
                    if (!(child instanceof ChatMessageCell)) continue;
                    ChatMessageCell cell = (ChatMessageCell) child;
                    boolean visible = child.getGlobalVisibleRect(visibleRect);
                    float clipTop = 0f;
                    float clipBottom = 0f;
                    if (visible) {
                        child.getLocationOnScreen(childLocation);
                        clipTop = Math.max(0, visibleRect.top - childLocation[1]);
                        clipBottom = Math.max(
                                0,
                                childLocation[1] + child.getHeight() - visibleRect.bottom
                        );
                    }
                    cell.shouldCheckVisibleOnScreen = true;
                    cell.setVisibleOnScreen(visible, clipTop, clipBottom);
                }
            }
        }

        void release() {
            if (released) return;
            setStaticMediaActive(false);
            released = true;
            discardBuildInputs();
            checkedReplies.clear();
            setLayerType(View.LAYER_TYPE_NONE, null);
            for (int i = 0; i < entities.size(); i++) {
                entities.get(i).prepareToDraw(false);
            }
            removeAllViews();
            entities.clear();
            headerAvatarReceiver = null;
        }

        @Override
        protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
            super.onSizeChanged(width, height, oldWidth, oldHeight);
            int mediaRadius = SharedConfig.bubbleRadius > 2
                    ? SharedConfig.bubbleRadius - 2
                    : SharedConfig.bubbleRadius;
            telegramMediaPreview = singleMessageQuote
                    && width > 0
                    && height <= width * MAX_INLINE_PHOTO_ASPECT_RATIO;
            cornerRadius = telegramMediaPreview
                    ? AndroidUtilities.dp(mediaRadius)
                    : AndroidUtilities.dpf2(24);
            bounds.set(0, 0, width, height);
            borderBounds.set(bounds);
            float halfStroke = borderPaint.getStrokeWidth() / 2f;
            borderBounds.inset(halfStroke, halfStroke);
            clipPath.rewind();
            if (width > 0 && height > 0) {
                clipPath.addRoundRect(bounds, cornerRadius, cornerRadius, Path.Direction.CW);
            }
        }

        @Override
        protected void dispatchDraw(Canvas canvas) {
            boolean applyOuterRounding = !drawingToBitmap || !bypassOuterRoundingForBitmap;
            int save = canvas.save();
            if (applyOuterRounding) {
                canvas.clipPath(clipPath);
            }
            if (wallpaper != null) {
                drawWallpaper(canvas);
            } else {
                canvas.drawColor(wallpaperColor);
            }
            canvas.drawRect(bounds, overlayPaint);
            super.dispatchDraw(canvas);
            canvas.restoreToCount(save);
            if (applyOuterRounding && !telegramMediaPreview) {
                canvas.drawRoundRect(borderBounds, cornerRadius, cornerRadius, borderPaint);
            }
        }

        private void drawWallpaper(Canvas canvas) {
            if (wallpaper instanceof BitmapDrawable
                    && ((BitmapDrawable) wallpaper).getTileModeX() == Shader.TileMode.REPEAT) {
                int save = canvas.save();
                float scale = 2f / AndroidUtilities.density;
                canvas.scale(scale, scale);
                wallpaper.setBounds(
                        0,
                        0,
                        (int) Math.ceil(getWidth() / scale),
                        (int) Math.ceil(getHeight() / scale)
                );
                wallpaper.draw(canvas);
                canvas.restoreToCount(save);
                return;
            }
            if (wallpaper instanceof ColorDrawable
                    || wallpaper instanceof GradientDrawable
                    || wallpaper instanceof MotionBackgroundDrawable
                    && !((MotionBackgroundDrawable) wallpaper).hasPattern()) {
                wallpaper.setBounds(0, 0, getWidth(), getHeight());
                wallpaper.draw(canvas);
                return;
            }
            int intrinsicWidth = wallpaper.getIntrinsicWidth();
            int intrinsicHeight = wallpaper.getIntrinsicHeight();
            if (intrinsicWidth <= 0 || intrinsicHeight <= 0) {
                wallpaper.setBounds(0, 0, getWidth(), getHeight());
                wallpaper.draw(canvas);
                return;
            }
            float scale = Math.max(
                    getWidth() / (float) intrinsicWidth,
                    getHeight() / (float) intrinsicHeight
            );
            int width = (int) Math.ceil(intrinsicWidth * scale);
            int height = (int) Math.ceil(intrinsicHeight * scale);
            int left = (getWidth() - width) / 2;
            int top = (getHeight() - height) / 2;
            wallpaper.setBounds(left, top, left + width, top + height);
            wallpaper.draw(canvas);
        }

        private static Drawable cloneDrawable(Drawable source) {
            if (source instanceof MotionBackgroundDrawable) {
                MotionBackgroundDrawable motion = (MotionBackgroundDrawable) source;
                int[] colors = motion.getColors();
                if (colors != null && colors.length >= 4) {
                    MotionBackgroundDrawable copy = new MotionBackgroundDrawable(
                            colors[0], colors[1], colors[2], colors[3], false
                    );
                    Bitmap pattern = motion.getPatternBitmap();
                    if (pattern != null && !pattern.isRecycled()) {
                        copy.setPatternBitmap(motion.getIntensity(), pattern);
                        copy.setPatternColorFilter(copy.getPatternColor());
                    }
                    return copy;
                }
            }
            if (source == null || source.getConstantState() == null) return null;
            try {
                return source.getConstantState()
                        .newDrawable(ApplicationLoader.applicationContext.getResources())
                        .mutate();
            } catch (Throwable error) {
                FileLog.e(error);
                return null;
            }
        }

        private static int resolveWallpaperColor(
                Drawable wallpaper,
                Theme.ResourcesProvider resourcesProvider,
                boolean dark
        ) {
            if (wallpaper instanceof ColorDrawable) {
                return ColorUtils.setAlphaComponent(((ColorDrawable) wallpaper).getColor(), 255);
            }
            if (wallpaper instanceof MotionBackgroundDrawable) {
                int[] colors = ((MotionBackgroundDrawable) wallpaper).getColors();
                if (colors != null && colors.length >= 4) {
                    int average = colors[0];
                    for (int i = 1; i < colors.length; i++) {
                        if (colors[i] != 0) {
                            average = AndroidUtilities.getAverageColor(average, colors[i]);
                        }
                    }
                    return ColorUtils.setAlphaComponent(average, 255);
                }
            }

            int themeColor = Theme.getColor(Theme.key_chat_wallpaper, resourcesProvider);
            if (themeColor != 0 && themeColor != Theme.getDefaultColor(Theme.key_chat_wallpaper)) {
                return ColorUtils.setAlphaComponent(themeColor, 255);
            }

            Theme.ThemeInfo activeTheme = Theme.getActiveTheme();
            int fallback = activeTheme != null ? activeTheme.getPreviewBackgroundColor() : 0;
            if (fallback == 0
                    || activeTheme != null && activeTheme.isDark() != dark) {
                fallback = dark ? 0xff17212b : 0xffe1e9f0;
            }
            return ColorUtils.setAlphaComponent(fallback, 255);
        }
    }

}
