/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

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
        synchronized (LEGACY_SAVE_LOCK) {
            pending = pendingLegacySave;
            pendingLegacySave = null;
        }
        if (pending == null) return true;
        QuoteSheet quoteSheet = pending.quoteSheet.get();
        if (quoteSheet == null || quoteSheet.dismissed || quoteSheet.chatActivity != chatActivity) {
            return true;
        }

        boolean granted = grantResults != null
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) {
            quoteSheet.saving = false;
            quoteSheet.setBusy(false, null);
            quoteSheet.showSheetStatus(R.string.NM_QC_Failed);
            return true;
        }
        quoteSheet.saveToGallery(pending.file);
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
        return !messages.isEmpty() && messages.size() <= MAX_MESSAGES && areMessagesEligible(messages);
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
        ArrayList<MessageObject> messages = collectSelection(chatActivity);
        AndroidUtilities.runOnUIThread(() -> {
            if (canOpenMessages(chatActivity, messages)) {
                chatActivity.clearSelectionMode(true, () -> open(chatActivity, messages));
            }
        });
    }

    public static void updateActionModeVisibility(ActionBarMenu actionMode, ChatActivity chatActivity) {
        if (actionMode == null) return;
        ArrayList<MessageObject> messages = collectSelection(chatActivity);
        boolean visible = isChatEligible(chatActivity)
                && !messages.isEmpty()
                && areMessagesEligible(messages);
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
        if (!areMessagesEligible(messages)) {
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
        return chatActivity != null
                && !chatActivity.isSecretChat()
                && !chatActivity.isPeerNoForwards()
                && !chatActivity.isReport();
    }

    private static boolean areMessagesEligible(ArrayList<MessageObject> messages) {
        for (MessageObject message : messages) {
            if (!isMessageEligible(message)) return false;
        }
        return true;
    }

    private static boolean isMessageEligible(MessageObject message) {
        if (message == null || message.messageOwner == null) return false;
        TLRPC.Message owner = message.messageOwner;
        long dialogId = dialogId(owner);
        return !owner.noforwards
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
        TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
        MessageObject reply = message.replyMessageObject;
        if (header == null || header.reply_to_msg_id == 0 || header.reply_to_ephemeral
                || !isMessageEligible(reply) || reply.getId() != header.reply_to_msg_id) {
            return null;
        }
        long expected = header.reply_to_peer_id == null ? dialogId(message.messageOwner)
                : DialogObject.getPeerDialogId(header.reply_to_peer_id);
        long referenced = dialogId(reply.messageOwner);
        if (expected == 0 || expected != referenced) return null;
        if (header.quote_rich != null && !header.quote_rich.isEmpty() && TextUtils.isEmpty(header.quote_text)) return null;
        if (!TextUtils.isEmpty(header.quote_text) && (reply.messageOwner.action != null
                || QuotePrivacyView.replyExcerptStart(header, reply.messageOwner.message) < 0)) return null;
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
            String key = dialogId(message.messageOwner) + ":" + message.getId();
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

    private static void saveQuoteToGallery(File source, Utilities.Callback<Uri> callback) {
        EXPORT_QUEUE.postRunnable(() -> {
            Uri result = null;
            if (source != null && source.isFile()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    result = saveQuoteWithMediaStore(source);
                } else {
                    result = saveQuoteToLegacyPictures(source);
                }
            }
            Uri savedUri = result;
            AndroidUtilities.runOnUIThread(() -> callback.run(savedUri));
        });
    }

    private static Uri saveQuoteWithMediaStore(File source) {
        ContentResolver resolver = ApplicationLoader.applicationContext.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, source.getName());
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(
                MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + File.separator + "NimarkoGram"
        );
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("Unable to create gallery item");
            try (FileInputStream input = new FileInputStream(source);
                 OutputStream output = resolver.openOutputStream(uri, "w")) {
                if (output == null) throw new IOException("Unable to open gallery item");
                copyStream(input, output);
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (resolver.update(uri, values, null, null) <= 0) {
                throw new IOException("Unable to publish gallery item");
            }
            return uri;
        } catch (Throwable error) {
            FileLog.e(error);
            if (uri != null) {
                try {
                    resolver.delete(uri, null, null);
                } catch (Throwable deleteError) {
                    FileLog.e(deleteError);
                }
            }
            return null;
        }
    }

    private static Uri saveQuoteToLegacyPictures(File source) {
        File directory = new File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                "NimarkoGram"
        );
        File destination = null;
        try {
            if (!directory.exists() && !directory.mkdirs()) {
                throw new IOException("Unable to create gallery directory");
            }
            destination = uniqueFile(directory, source.getName());
            try (FileInputStream input = new FileInputStream(source);
                 FileOutputStream output = new FileOutputStream(destination)) {
                copyStream(input, output);
            }
            AndroidUtilities.addMediaToGallery(destination);
            return Uri.fromFile(destination);
        } catch (Throwable error) {
            FileLog.e(error);
            if (destination != null && destination.exists()) destination.delete();
            return null;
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

        PendingLegacySave(QuoteSheet quoteSheet, File file) {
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
        private final int[] spoilers, quoteSpoilers;

        TextSnapshot(TLRPC.Message source) {
            TLRPC.MessageReplyHeader header = source.reply_to;
            body = source.message;
            quote = header == null ? null : header.quote_text;
            quoteOffset = header == null ? 0 : header.quote_offset;
            explicitOffset = header != null && (header.flags & TLObject.FLAG_10) != 0;
            spoilers = copySpoilers(source.entities);
            quoteSpoilers = copySpoilers(header == null ? null : header.quote_entities);
        }

        boolean matches(TLRPC.Message source) {
            if (source == null || !TextUtils.equals(body, source.message) || !matchesSpoilers(source.entities, spoilers)) return false;
            TLRPC.MessageReplyHeader header = source.reply_to;
            return TextUtils.equals(quote, header == null ? null : header.quote_text)
                    && (TextUtils.isEmpty(quote) || header.quote_offset == quoteOffset
                            && explicitOffset == ((header.flags & TLObject.FLAG_10) != 0))
                    && matchesSpoilers(header == null ? null : header.quote_entities, quoteSpoilers);
        }

        private static int[] copySpoilers(ArrayList<TLRPC.MessageEntity> entities) {
            if (entities == null) return NONE;
            int[] ranges = null;
            int count = 0;
            for (int i = 0; i < entities.size(); i++) {
                TLRPC.MessageEntity e = entities.get(i);
                if (!(e instanceof TLRPC.TL_messageEntitySpoiler) || e.length <= 0) continue;
                if (ranges == null) ranges = new int[entities.size() * 2];
                ranges[count++] = e.offset;
                ranges[count++] = e.length;
            }
            return count == 0 ? NONE : java.util.Arrays.copyOf(ranges, count);
        }

        private static boolean matchesSpoilers(ArrayList<TLRPC.MessageEntity> entities, int[] ranges) {
            int count = 0;
            for (int i = 0; entities != null && i < entities.size(); i++) {
                TLRPC.MessageEntity e = entities.get(i);
                if (!(e instanceof TLRPC.TL_messageEntitySpoiler) || e.length <= 0) continue;
                if (count == ranges.length || e.offset != ranges[count] || e.length != ranges[count + 1]) return false;
                count += 2;
            }
            return count == ranges.length;
        }
    }

    private static final class QuoteSheet {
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

        QuoteSheet(ChatActivity chatActivity, ArrayList<MessageObject> messages) {
            this.chatActivity = chatActivity;
            this.activity = chatActivity.getParentActivity();
            this.resourcesProvider = chatActivity.getResourceProvider();
            this.messages = messages;
            privacy = new QuotePrivacy(messages.size());
            bodies = new String[messages.size()];
            sourceText = new TextSnapshot[messages.size()];
            replyText = new TextSnapshot[messages.size()];
            for (int i = 0; i < bodies.length; i++) {
                MessageObject message = messages.get(i);
                bodies[i] = QuotePrivacyView.body(message);
                sourceText[i] = new TextSnapshot(message.messageOwner);
                MessageObject reply = eligibleReply(message);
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
                        EditStep step = undoPrivacy.pop();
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
                    return (privacyEditor == null || e.getActionMasked() == MotionEvent.ACTION_CANCEL) && super.dispatchTouchEvent(e);
                }

                @Override public boolean dispatchHoverEvent(MotionEvent e) {
                    return privacyEditor == null && super.dispatchHoverEvent(e);
                }

                @Override public boolean onGenericMotionEvent(MotionEvent event) {
                    if (privacyEditor != null) return false;
                    if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) scrollIntent++;
                    return super.onGenericMotionEvent(event);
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
                        downY = event.getY();
                        recordedDrag = false;
                    } else if (action == MotionEvent.ACTION_MOVE && !recordedDrag && Math.abs(event.getY() - downY) > slop) {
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
                    if (previewBoundsHeight < 0 || quoteCard == null || !quoteCard.isBuildComplete()) return;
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
                        checkSourceProtection();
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

        private void openPrivacy() {
            if (!canEditPrivacy() || !checkSourceProtection()) return;
            if (privacyEditor != null) return;
            if (bitmapPreview != null) {
                bitmapPreview.animate().cancel();
                bitmapPreview.release();
                previewFrame.removeView(bitmapPreview);
                bitmapPreview = null;
                previewBitmap = null;
                quoteCard.setVisibility(View.VISIBLE);
                quoteCard.setStaticMediaActive(true);
                quoteCard.updateVisibleMediaState();
            }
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
                privacyEditor = new QuotePrivacyEditor(activity, resourcesProvider, bodies, privacy,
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

        private void updatePrivacy(QuotePrivacy next, EditStep restore) {
            if (!canEditPrivacy() || !checkSourceProtection() || next == privacy) return;
            if (privacyEditor != null) inspectorChanged = true;
            inspectorMotion.finish();
            disposeLeavingEditor();
            rootView.clearMaskFeedback();
            cancelUndoReveal();
            if (heldEditedPreview != null && !heldEditedPreview.privacy.covers(next)) discardHeldPreview();
            revealRestoredPreview = restore != null && privacyEditor == null;
            if (revealRestoredPreview && privacy.isEdited() && privacy.covers(next) && previewReady && bitmapPreview == null
                    && quoteCard != null && quoteCard.usesPrivacyLayout()) {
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
            if (settled || userMoved) {
                pendingScrollY = scrollView.getScrollY();
                anchorIndex = -1;
                anchorBottom = pendingScrollY > 0 && !scrollView.canScrollVertically(1);
                QuoteCardView old = quoteCard != null ? quoteCard : heldEditedPreview;
                if (old != null && old.isBuildComplete() && pendingScrollY > 0 && !anchorBottom) {
                    int localY = pendingScrollY - old.getTop();
                    anchorIndex = old.findAnchor(localY);
                    anchorOffset = localY - old.anchorTop(anchorIndex);
                }
            }
            EditStep bookmark = restore != null ? restore : recordPrivacyEdit(next, settled);
            privacy = next;
            if (restore != null && privacyEditor != null) privacyEditor.restoreRevision(next, bodies);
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
        }

        private void renderControls() {
            if (privacyEditor != null) privacyEditor.setEditingEnabled(!actionsBusy && !dismissed);
            rootView.setRepeatExportGuard(repeatGuard == ExportAction.SAVE, repeatGuard == ExportAction.SHARE);
            rootView.render(privacyEditor != null, previewReady, previewShown, actionsBusy,
                    exportFeedbackVisible, exporting && exportCancelEnabled, hasPrivacyUndo());
        }

        private final TextSnapshot[] sourceText, replyText;

        private boolean hasCurrentText() {
            for (int i = 0; i < messages.size(); i++) {
                MessageObject message = messages.get(i);
                if (!sourceText[i].matches(message.messageOwner)) return false;
                if (replyText[i] != null && (message.replyMessageObject == null
                        || !replyText[i].matches(message.replyMessageObject.messageOwner))) return false;
            }
            return true;
        }

        private boolean isSourceEligible() {
            return isChatEligible(chatActivity) && areMessagesEligible(messages) && hasCurrentText()
                    && (quoteCard == null || quoteCard.hasEligibleReplies(messages))
                    && (heldEditedPreview == null || heldEditedPreview.hasEligibleReplies(messages));
        }

        private boolean checkSourceProtection() {
            if (dismissed) return false;
            if (isSourceEligible()) return true;
            rootView.stage.setVisibility(View.INVISIBLE);
            showError(chatActivity, hasCurrentText() ? R.string.NM_QC_Protected : R.string.QuoteOutdated);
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
                if (previewShown && card.usesPrivacyLayout()) {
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
                        if (scrollIntent == previewAnchorIntent) applyScrollAnchor(card);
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
                        exactScroll = null;
                        scrollLayoutPending = false;
                    }
                    return true;
                }
            });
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
            writePng(action, generation, size, document, rounded, null,
                    (canvas, top, rows) -> paintQuote(canvas, card, generation, width, height, size, rounded));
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
            if (!isExportValid(generation) || quoteCard != card || !isSourceEligible()) {
                throw new CancellationException();
            }
            if (card.getWidth() != width || card.getHeight() != height) {
                throw new IOException("Quote layout changed while exporting");
            }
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
                        pendingLegacySave = new PendingLegacySave(this, file);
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
                saveToGallery(file);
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
            TLRPC.Chat chat = chatActivity.getCurrentChat();
            return chat == null || ChatObject.canSendDocument(chat);
        }

        private void saveToGallery(File file) {
            if (dismissed || sheet.isDismissed() || activity.isFinishing() || activity.isDestroyed()
                    || !checkSourceProtection()) return;
            saveQuoteToGallery(file, uri -> {
                saving = false;
                setBusy(false, null);
                showSheetStatus(uri == null ? R.string.NM_QC_Failed : R.string.NM_QC_Saved);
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
        private final Context context;
        private ArrayList<MessageObject> messages;
        private String[] bodies;
        private final QuotePrivacy privacy;
        private final boolean privacyLayout;
        private final Set<MessageObject> projected = Collections.newSetFromMap(new IdentityHashMap<>());
        private final ArrayList<Integer> rowStarts = new ArrayList<>();
        private final IdentityHashMap<MessageObject, MessageObject> replies = new IdentityHashMap<>();
        private final android.util.SparseArray<WeakReference<MessageObject>> checkedReplies = new android.util.SparseArray<>();
        private final ArrayList<ArrayList<MessageObject>> pendingSegments;
        private final int[][] segmentIndices;
        private final ArrayList<MessageEntityView> entities = new ArrayList<>();
        private final ArrayList<ImageReceiver> privacyImages = new ArrayList<>();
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
            this.context = context;
            this.messages = messages;
            this.bodies = bodies;
            this.privacy = privacy;
            pendingSegments = planRows(messages, privacy);
            segmentIndices = new int[pendingSegments.size()][];
            for (int s = 0; s < segmentIndices.length; s++) {
                ArrayList<MessageObject> segment = pendingSegments.get(s);
                int[] indices = new int[segment.size()];
                for (int i = 0; i < indices.length; i++) indices[i] = messages.indexOf(segment.get(i));
                segmentIndices[s] = indices;
            }
            privacyLayout = projected.size() == messages.size();
            if (!privacy.hides(QuotePrivacy.REPLIES)) {
                for (int i = 0; i < messages.size(); i++) {
                    if (privacy.isWholeMessageMasked(i)) continue;
                    MessageObject message = messages.get(i);
                    MessageObject reply = eligibleReply(message);
                    if (reply != null) {
                        replies.put(message, reply);
                        checkedReplies.put(i, new WeakReference<>(reply));
                    }
                }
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
            requiresLivePreview = !projected.isEmpty() || containsLivePreviewContent(messages);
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
            MessageObject first = segment.get(0);
            int index = segmentIndices[nextSegment - 1][0];
            if (projected.contains(first)) {
                QuotePrivacyView.addRow(this, resourcesProvider, messages, bodies, privacy,
                        index, replies.get(first), privacyImages);
            } else {
                addMessageEntity(context, segment, nextSegment < pendingSegments.size());
            }
            rowStarts.add(index);
            if (!isBuildComplete()) return true;
            discardBuildInputs();
            return false;
        }

        private void discardBuildInputs() {
            messages = null;
            bodies = null;
            projected.clear();
            replies.clear();
            for (ArrayList<MessageObject> segment : pendingSegments) segment.clear();
        }

        boolean isBuildComplete() {
            return nextSegment >= pendingSegments.size();
        }

        int findAnchor(int relativeY) {
            int result = -1;
            for (int i = 0; i < rowStarts.size(); i++) {
                View row = getChildAt(i + 1);
                if (row == null || row.getTop() > relativeY) break;
                result = rowStarts.get(i);
                if (row instanceof MessageEntityView) {
                    MessageEntityView entity = (MessageEntityView) row;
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
                }
                if (row.getBottom() > relativeY) break;
            }
            return result;
        }

        int anchorTop(int index) {
            if (index < 0 || rowStarts.isEmpty()) return 0;
            for (int i = 0; i < rowStarts.size(); i++) {
                View row = getChildAt(i + 1);
                if (row instanceof MessageEntityView) {
                    MessageEntityView entity = (MessageEntityView) row;
                    for (int j = 0; j < entity.listView.getChildCount(); j++) {
                        View cell = entity.listView.getChildAt(j);
                        if (innerIndex(i, entity, cell) == index) return cellTop(cell);
                    }
                    for (int candidate : segmentIndices[i]) if (candidate == index) return row.getTop();
                } else if (rowStarts.get(i) == index) {
                    return row.getTop();
                }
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

        boolean usesPrivacyLayout() {
            return privacyLayout;
        }

        boolean hasEligibleReplies(List<MessageObject> sheetMessages) {
            for (int i = 0; i < checkedReplies.size(); i++) {
                int index = checkedReplies.keyAt(i);
                MessageObject reply = checkedReplies.valueAt(i).get();
                if (reply == null || index >= sheetMessages.size() || eligibleReply(sheetMessages.get(index)) != reply) return false;
            }
            return true;
        }

        private static boolean hasTextSpoiler(ArrayList<TLRPC.MessageEntity> entities) {
            if (entities == null) return false;
            for (TLRPC.MessageEntity entity : entities) {
                if (entity instanceof TLRPC.TL_messageEntitySpoiler && entity.length > 0) return true;
            }
            return false;
        }

        private boolean replyNeedsProjection(ArrayList<MessageObject> source, MessageObject message) {
            MessageObject reply = message.replyMessageObject;
            if (reply == null || reply.messageOwner == null || message.messageOwner.reply_to == null) return false;
            TLRPC.MessageReplyHeader header = message.messageOwner.reply_to;
            if (hasTextSpoiler(reply.messageOwner.entities) || hasTextSpoiler(header.quote_entities)) return true;
            int index = QuotePrivacyView.selectedReplyIndex(source, reply);
            if (index < 0 || source.get(index) == reply) return false;
            MessageObject selected = source.get(index);
            return !TextUtils.equals(selected.messageOwner.message, reply.messageOwner.message)
                    || !TextUtils.equals(QuotePrivacyView.body(selected), QuotePrivacyView.body(reply));
        }

        private ArrayList<ArrayList<MessageObject>> planRows(ArrayList<MessageObject> source, QuotePrivacy state) {
            ArrayList<ArrayList<MessageObject>> result = new ArrayList<>();
            for (int i = 0; i < source.size(); i++) {
                MessageObject message = source.get(i);
                if (!canCopyForNative(message.messageOwner) || hasTextSpoiler(message.messageOwner.entities)
                        || replyNeedsProjection(source, message)
                        || state.isMasked(i) || state.hides(QuotePrivacy.AVATARS) || state.hides(QuotePrivacy.DATES)
                        || message.messageOwner.reply_to != null && state.isEdited()) {
                    projected.add(message);
                }
            }
            ArrayList<ArrayList<MessageObject>> nativeGroups = splitIntoNativeGroups(source);
            if (projected.isEmpty()) return nativeGroups;
            for (ArrayList<MessageObject> group : nativeGroups) {
                long gid = group.get(0).getGroupIdForUse();
                boolean album = gid != 0 && group.size() > 1;
                boolean projectedMember = false;
                for (MessageObject message : group) {
                    album &= message.getGroupIdForUse() == gid;
                    projectedMember |= projected.contains(message);
                }
                if (album && !projectedMember) {
                    result.add(group);
                    continue;
                }
                if (album) projected.addAll(group);
                ArrayList<MessageObject> nativeRun = new ArrayList<>();
                for (MessageObject message : group) {
                    if (projected.contains(message)) {
                        flushRegularMessages(result, nativeRun);
                        result.add(new ArrayList<>(Collections.singletonList(message)));
                    } else {
                        nativeRun.add(message);
                    }
                }
                flushRegularMessages(result, nativeRun);
            }
            return result;
        }

        private static boolean canCopyForNative(TLRPC.Message owner) {
            return (owner instanceof TLRPC.TL_message || owner instanceof TLRPC.TL_messageService)
                    && (owner.action == null || owner.action.photo == null)
                    && (owner.media == null || owner.media.storyItem == null);
        }

        private void addHeader(ChatActivity chatActivity, ArrayList<MessageObject> entries) {
            boolean hideDate = privacy.hides(QuotePrivacy.DATES);
            headerAvatarReceiver = QuoteAttributionHeader.addTo(this, chatActivity, resourcesProvider, wallpaperColor,
                    privacy.hides(QuotePrivacy.AVATARS), hideDate,
                    hideDate ? null : formatQuoteDate(entries.get(0).messageOwner.date));
        }

        private static String formatQuoteDate(long timestamp) {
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
                Context context,
                ArrayList<MessageObject> segment,
                boolean addBottomGap
        ) {
            MessageEntityView entity = new MessageEntityView(
                    context,
                    new PointF(0, 0),
                    segment,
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
                    TLRPC.Message copy = super.copyMessage(owner);
                    detachNativeText(copy);
                    copy.replyMessage = null;
                    copy.reply_to = null;
                    copy.replyStory = null;
                    copy.flags &= ~TLRPC.MESSAGE_FLAG_REPLY;
                    for (MessageObject message : segment) {
                        if (message.messageOwner != owner) continue;
                        if (message.replyMessageObject != null) {
                            copy.replyMessage = new TLRPC.TL_messageEmpty();
                        }
                        MessageObject reply = replies.get(message);
                        if (reply != null && canCopyForNative(reply.messageOwner)) {
                            TLRPC.Message replyCopy = super.copyMessage(reply.messageOwner);
                            detachNativeText(replyCopy);
                            replyCopy.replyMessage = null;
                            replyCopy.reply_to = null;
                            replyCopy.replyStory = null;
                            replyCopy.flags &= ~TLRPC.MESSAGE_FLAG_REPLY;
                            copy.replyMessage = replyCopy;
                            copy.reply_to = copyReplyHeader(owner.reply_to, reply);
                            copy.flags |= TLRPC.MESSAGE_FLAG_REPLY;
                        }
                        break;
                    }
                    return copy;
                }
            };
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

        private static TLRPC.MessageReplyHeader copyReplyHeader(TLRPC.MessageReplyHeader source,
                                                               MessageObject reply) {
            TLRPC.TL_messageReplyHeader copy = new TLRPC.TL_messageReplyHeader();
            copy.reply_to_msg_id = source.reply_to_msg_id;
            copy.reply_to_peer_id = source.reply_to_peer_id;
            copy.reply_to_top_id = source.reply_to_top_id;
            copy.forum_topic = source.forum_topic;
            if (!TextUtils.isEmpty(source.quote_text)) {
                int offset = QuotePrivacyView.replyExcerptStart(source, reply.messageOwner.message);
                copy.quote_text = QuotePrivacyView.replyExcerpt(source, QuotePrivacyView.body(reply), offset);
                copy.quote_offset = offset;
                copy.flags |= TLObject.FLAG_6 | TLObject.FLAG_10;
                copy.quote = source.quote;
            }
            return copy;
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
            for (ImageReceiver image : privacyImages) {
                if (isPendingHeaderAvatar(image)) return true;
            }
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

        private static boolean containsLivePreviewContent(ArrayList<MessageObject> messages) {
            for (int i = 0; i < messages.size(); i++) {
                if (messageNeedsLivePreview(messages.get(i), true)) return true;
            }
            return false;
        }

        private static boolean messageNeedsLivePreview(MessageObject message, boolean inspectReply) {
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
            return inspectReply
                    && message.replyMessageObject != null
                    && messageNeedsLivePreview(message.replyMessageObject, false);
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
            for (ImageReceiver image : privacyImages) {
                if (image.getDrawable() != null) image.setCurrentAlpha(1f);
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
            privacyImages.clear();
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

        private static ArrayList<ArrayList<MessageObject>> splitIntoNativeGroups(ArrayList<MessageObject> messages) {
            ArrayList<ArrayList<MessageObject>> result = new ArrayList<>();
            Set<String> consumed = new HashSet<>();
            ArrayList<MessageObject> regularMessages = new ArrayList<>();
            for (int i = 0; i < messages.size(); i++) {
                MessageObject message = messages.get(i);
                long groupId = message.getGroupIdForUse();
                if (groupId == 0) {
                    regularMessages.add(message);
                    continue;
                }
                long dialog = dialogId(message.messageOwner);
                String groupKey = dialog + ":" + groupId;
                if (consumed.contains(groupKey)) continue;
                ArrayList<MessageObject> group = new ArrayList<>();
                for (int j = 0; j < messages.size(); j++) {
                    MessageObject candidate = messages.get(j);
                    if (dialogId(candidate.messageOwner) == dialog
                            && candidate.getGroupIdForUse() == groupId) {
                        group.add(candidate);
                    }
                }
                consumed.add(groupKey);
                if (group.size() <= 1) {
                    regularMessages.add(message);
                    continue;
                }
                flushRegularMessages(result, regularMessages);
                result.add(group);
            }
            flushRegularMessages(result, regularMessages);
            return result;
        }

        private static void flushRegularMessages(
                ArrayList<ArrayList<MessageObject>> result,
                ArrayList<MessageObject> regularMessages
        ) {
            if (regularMessages.isEmpty()) return;
            result.add(new ArrayList<>(regularMessages));
            regularMessages.clear();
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
