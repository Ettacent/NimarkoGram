/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.ui.Stories.recorder;

import android.text.SpannableString;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import org.telegram.SQLite.SQLiteCursor;
import org.telegram.SQLite.SQLiteDatabase;
import org.telegram.SQLite.SQLitePreparedStatement;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Emoji;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MediaDataController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.Utilities;
import org.telegram.messenger.VideoEditedInfo;
import org.telegram.tgnet.AbstractSerializedData;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

public class DraftsController {

    public static final int EXPIRATION_PERIOD = 1000 * 60 * 60 * 24 * 7; // 7 days

    public final int currentAccount;

    public DraftsController(int currentAccount) {
        this.currentAccount = currentAccount;
        loadFailed();
    }

    public final ArrayList<StoryEntry> drafts = new ArrayList<>();

    private void loadInternal(final boolean failed, Utilities.Callback<ArrayList<StoryDraft>> callback) {
        final MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        final Owner owner = new Owner();
        final HashSet<Long> changed = new HashSet<>();
        if (failed) {
            changedFailed = changed;
        } else {
            changedDrafts = changed;
            for (StoryEntry entry : drafts) changed.add(entry.draftId);
        }
        storage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            SQLiteCursor cursor = null;
            final ArrayList<StoryDraft> loadedDrafts = new ArrayList<>();
            try {
                SQLiteDatabase database = storage.getDatabase();
                if (database == null) {
                    return;
                }
                ArrayList<Long> todelete = new ArrayList<>();
                cursor = database.queryFinalized("SELECT id, data, type FROM story_drafts WHERE type = " + (failed ? "2" : "0 OR type = 1") + " ORDER BY date DESC");
                while (cursor.next()) {
                    long id = cursor.longValue(0);
                    NativeByteBuffer buffer = cursor.byteBufferValue(1);
                    if (buffer != null) {
                        try {
                            StoryDraft draft = new StoryDraft(buffer, true);
                            draft.id = id;
                            loadedDrafts.add(draft);
                        } catch (Exception e) {
                            FileLog.e(e);
                            todelete.add(id);
                        }
                        buffer.reuse();
                    }
                }
                if (cursor != null) {
                    cursor.dispose();
                }
                if (!todelete.isEmpty() && owner.current()) {
                    for (int i = 0; i < todelete.size(); ++i) {
                        database.executeFast("DELETE FROM story_drafts WHERE id = " + todelete.get(i)).stepThis().dispose();
                    }
                }
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                if (cursor != null) {
                    cursor.dispose();
                }
            }

            AndroidUtilities.runOnUIThread(() -> {
                if (!owner.current() || (failed ? changedFailed : changedDrafts) != changed) return;
                if (failed) changedFailed = null;
                else changedDrafts = null;
                for (int i = loadedDrafts.size() - 1; i >= 0; --i) {
                    if (changed.contains(loadedDrafts.get(i).id)) loadedDrafts.remove(i);
                }
                callback.run(loadedDrafts);
            });
        });
    }

    private boolean loaded, loading;
    public void load() {
        if (loaded || loading) {
            return;
        }

        loading = true;
        loadInternal(false, loadedDrafts -> {
            final long now = System.currentTimeMillis();
            ArrayList<Long> ids = new ArrayList<>();
            ArrayList<StoryEntry> deleteEntries = new ArrayList<>();
            for (int i = 0; i < loadedDrafts.size(); ++i) {
                StoryEntry entry = loadedDrafts.get(i).toEntry();
                if (entry == null) {
                    continue;
                }
                if (
                    !entry.isCollage() && (
                        entry.file == null ||
                        !entry.file.exists()
                    ) ||
                    (entry.isEdit ?
                        (now > entry.editExpireDate) :
                        (now - entry.draftDate > EXPIRATION_PERIOD)
                    )
                ) {
                    deleteEntries.add(entry);
                } else {
                    drafts.add(entry);
                    ids.add(entry.draftId);
                }
            }
            delete(deleteEntries);

            loading = false;
            loaded = true;

            NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.storiesDraftsUpdated);
        });
    }

    private boolean loadedFailed, loadingFailed;
    private void loadFailed() {
        if (loadedFailed || loadingFailed) {
            return;
        }

        loadingFailed = true;
        loadInternal(true, loadedDrafts -> {
            final long now = System.currentTimeMillis();
            ArrayList<Long> ids = new ArrayList<>();
            ArrayList<StoryEntry> deleteEntries = new ArrayList<>();
            ArrayList<StoryEntry> appendEntries = new ArrayList<>();
            for (int i = 0; i < loadedDrafts.size(); ++i) {
                StoryEntry entry = loadedDrafts.get(i).toEntry();
                if (entry == null) {
                    continue;
                }
                if (
                    !entry.isCollage() && (
                        entry.file == null ||
                        !entry.file.exists()
                    ) ||
                    now - entry.draftDate > EXPIRATION_PERIOD
                ) {
                    deleteEntries.add(entry);
                } else {
                    appendEntries.add(entry);
                    ids.add(entry.draftId);
                }
            }
            delete(deleteEntries);

            loadingFailed = false;
            loadedFailed = true;

            MessagesController.getInstance(currentAccount).getStoriesController().putUploadingDrafts(appendEntries);
        });
    }

    public void edit(StoryEntry entry) {
        if (entry == null) {
            return;
        }
        prepare(entry);
        for (int i = drafts.size() - 1; i >= 0; --i) {
            if (drafts.get(i).draftId == entry.draftId) drafts.remove(i);
        }
        if (!entry.isError) {
            drafts.add(0, entry);
        }
        persist(entry, true);
    }

    private void prepare(StoryEntry entry) {
        if (entry == null) {
            return;
        }

        if (entry.draftId == 0)
            entry.draftId = Utilities.random.nextLong();
        entry.draftDate = System.currentTimeMillis();
        entry.isDraft = true;

        if (entry.fileDeletable) {
            entry.file = prepareFile(entry.file);
        }
        entry.filterFile = prepareFile(entry.filterFile);
        entry.paintFile = prepareFile(entry.paintFile);
        entry.draftThumbFile = prepareFile(entry.draftThumbFile);
    }

    private File draftsFolder;
    private File prepareFile(File file) {
        if (file == null) {
            return null;
        }
        if (draftsFolder == null) {
            draftsFolder = new File(FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE), "drafts");
            if (!draftsFolder.exists()) {
                draftsFolder.mkdir();
            }
        }
        if (!draftsFolder.equals(file.getParentFile())) {
            File newFile = new File(draftsFolder, file.getName());
            if (!newFile.exists() && file.renameTo(newFile)) {
                return newFile;
            }
        }
        return file;
    }

    public void append(StoryEntry entry) {
        if (entry == null || entry.isRepostMessage) {
            return;
        }
        final boolean replace = drafts.contains(entry);
        if (!replace) entry.draftId = 0;
        prepare(entry);
        drafts.remove(entry);
        drafts.add(0, entry);
        persist(entry, replace);
    }

private volatile int generation;
    private HashSet<Long> changedDrafts;
    private HashSet<Long> changedFailed;
    private final HashMap<Long, CopyJob> pendingCopies = new HashMap<>();

    private final class Owner {
        private final int lifetime = generation;
        private final UserConfig account = UserConfig.getInstance(currentAccount);
        private final long user = account.getClientUserId();
        private final int login = account.loginTime;

        boolean current() {
            return lifetime == generation && user == account.getClientUserId() && login == account.loginTime;
        }
    }

    private void changed(long id) {
        if (changedDrafts != null) changedDrafts.add(id);
        if (changedFailed != null) changedFailed.add(id);
    }

    private static final class CopyJob {
        final File source;
        final FileInputStream input;
        final boolean video;
        final long id;
        volatile boolean cancelled;
        private boolean started, delivered;
        private long length;
        final StoryEntry entry;
        final Owner owner;
        StoryDraft snapshot;

        CopyJob(StoryEntry entry, Owner owner, StoryDraft snapshot) throws IOException {
            this.entry = entry;
            this.owner = owner;
            this.snapshot = snapshot;
            source = entry.file;
            video = entry.isVideo;
            id = entry.draftId;
            input = new FileInputStream(source);
        }

        void cancel() {
            synchronized (this) {
                if (cancelled) return;
                cancelled = true;
                if (started) return;
            }
            try {
                input.close();
            } catch (IOException e) {
                FileLog.e(e);
            }
        }

        boolean intact(File file) {
            try {
                android.system.StructStat stat = android.system.Os.stat(file.getAbsolutePath());
                return android.system.OsConstants.S_ISREG(stat.st_mode) && stat.st_size == length;
            } catch (android.system.ErrnoException | SecurityException ignored) {
                return false;
            }
        }

        File copy() {
            File target = null;
            boolean ready = false;
            try (FileInputStream stream = input) {
                if (cancelled) return null;
                length = stream.getChannel().size();
                if (length <= 0 || cancelled) return null;
                File cache = FileLoader.getDirectory(FileLoader.MEDIA_DIR_CACHE);
                if (cache == null || cancelled) return null;
                File dir = new File(cache, "drafts");
                if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) return null;
                target = File.createTempFile("story_", video ? ".mp4" : ".jpg", dir);
                try (FileOutputStream output = new FileOutputStream(target)) {
                    byte[] buffer = new byte[65536];
                    long remaining = length;
                    while (remaining > 0 && !cancelled) {
                        int n = stream.read(buffer, 0, (int) Math.min(remaining, buffer.length));
                        if (n <= 0 || cancelled) break;
                        output.write(buffer, 0, n);
                        remaining -= n;
                    }
                }
                ready = !cancelled && stream.getChannel().size() == length && target.length() == length;
            } catch (IOException | RuntimeException e) {
                if (!cancelled) FileLog.e(e);
                ready = false;
            }
            if (ready) return target;
            if (target != null) target.delete();
            return null;
        }
    }

    private void cancelCopy(long id) {
        CopyJob job = pendingCopies.remove(id);
        if (job != null) job.cancel();
    }

    private void persist(StoryEntry entry, boolean replace) {
        changed(entry.draftId);
        final Owner owner = new Owner();
        final StoryDraft snapshot = new StoryDraft(entry);
        final CopyJob pending = pendingCopies.get(entry.draftId);
        final boolean reuse = pending != null && !pending.cancelled && pending.owner.current()
                && pending.entry == entry && pending.source == entry.file && pending.video == entry.isVideo && !entry.fileDeletable;
        if (reuse) pending.snapshot = snapshot;
        else cancelCopy(entry.draftId);
        writeDraft(snapshot, replace, null, owner);
        if (!reuse && !entry.fileDeletable && entry.file != null && owner.user != 0) {
            try {
                final CopyJob job = new CopyJob(entry, owner, snapshot);
                pendingCopies.put(job.id, job);
                if (!Utilities.cacheClearQueue.postRunnable(() -> {
                    if (!owner.current()) job.cancel();
                    synchronized (job) {
                        if (job.started) return;
                        job.started = true;
                    }
                    final File file = job.copy();
                    AndroidUtilities.runOnUIThread(() -> finishCopy(entry, job, file, job.snapshot, owner));
                })) {
                    cancelCopy(job.id);
                }
            } catch (IOException | RuntimeException e) {
                cancelCopy(entry.draftId);
                FileLog.e(e);
            }
        }
        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.storiesDraftsUpdated);
    }

    private void finishCopy(StoryEntry entry, CopyJob job, File file, StoryDraft snapshot, Owner owner) {
        if (job.delivered) return;
        job.delivered = true;
        boolean current = pendingCopies.get(job.id) == job;
        if (current) pendingCopies.remove(job.id);
        if (file == null) return;
        if (!current || job.cancelled || job.id != entry.draftId || entry.fileDeletable || job.source != entry.file
                || !owner.current() || job.video != entry.isVideo || (!entry.isError && !drafts.contains(entry))
                || !job.intact(file)) {
            if (!Utilities.cacheClearQueue.postRunnable(file::delete)) file.delete();
            return;
        }
        entry.adoptDraftCopy(file);
        changed(job.id);
        writeDraft(snapshot, true, file, owner);
    }

    private void writeDraft(StoryDraft draft, boolean replace, File copy, Owner owner) {
        final MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        storage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            if (copy != null) {
                draft.file = copy.toString();
                draft.fileDeletable = true;
            }
            SQLitePreparedStatement state = null;
            NativeByteBuffer data = null;
            try {
                SQLiteDatabase database = storage.getDatabase();
                if (database == null) {
                    return;
                }

                state = database.executeFast(replace ? "REPLACE INTO story_drafts VALUES (?, ?, ?, ?)"
                        : "INSERT INTO story_drafts VALUES (?, ?, ?, ?)");
                state.requery();
                data = new NativeByteBuffer(draft.getObjectSize());
                draft.toStream(data);
                state.bindLong(1, draft.id);
                state.bindLong(2, draft.date);
                state.bindByteBuffer(3, data);
                int type = 0;
                if (draft.isError) {
                    type = 2;
                } else if (draft.isEdit) {
                    type = 1;
                }
                state.bindInteger(4, type);
                state.step();

            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                try {
                if (state != null) {
                    state.dispose();
                    }
                } finally {
                    if (data != null) {
                        data.reuse();
                    }
                }
            }
        });
    }

    public void deleteForEdit(TL_stories.StoryItem storyItem) {
        if (storyItem == null) {
            return;
        }
        ArrayList<StoryEntry> toDelete = new ArrayList<>();
        for (StoryEntry draft : drafts) {
            if (draft.isEdit && draft.editStoryId == storyItem.id) {
                FileLog.d("StoryDraft deleteForEdit storyId=" + storyItem.id);
                toDelete.add(draft);
            }
        }
        delete(toDelete);
    }

    public void deleteForEdit(long peerId, int storyId) {
        ArrayList<StoryEntry> toDelete = new ArrayList<>();
        for (StoryEntry draft : drafts) {
            if (draft.isEdit && draft.editStoryId == storyId && draft.editStoryPeerId == peerId) {
                FileLog.d("StoryDraft deleteForEdit (2) storyId=" + storyId);
                toDelete.add(draft);
            }
        }
        delete(toDelete);
    }

    public void saveForEdit(StoryEntry entry, long dialogId, TL_stories.StoryItem storyItem) {
        if (entry == null || entry.isRepostMessage || storyItem == null || storyItem.media == null) {
            return;
        }

        ArrayList<StoryEntry> toDelete = new ArrayList<>();
        for (StoryEntry draft : drafts) {
            if (draft != entry && draft.isEdit && draft.editStoryId == storyItem.id && draft.editStoryPeerId == dialogId) {
                toDelete.add(draft);
            }
        }
        delete(toDelete);

        final boolean replace = drafts.contains(entry);
        if (!replace) entry.draftId = 0;
        prepare(entry);
        entry.isEdit = true;
        entry.editStoryPeerId = dialogId;
        entry.editStoryId = storyItem.id;
        entry.editExpireDate = storyItem.expire_date * 1000L;
        entry.editDocumentId = storyItem.media.document == null ? 0 : storyItem.media.document.id;
        entry.editPhotoId = storyItem.media.photo == null ? 0 : storyItem.media.photo.id;
        drafts.remove(entry);
        drafts.add(0, entry);
        persist(entry, replace);
    }

    public StoryEntry getForEdit(long dialogId, TL_stories.StoryItem storyItem) {
        if (storyItem == null || storyItem.media == null) {
            return null;
        }
        for (StoryEntry draft : drafts) {
            if (draft.isEdit && storyItem.id == draft.editStoryId && dialogId == draft.editStoryPeerId) {
                if (storyItem.media.document != null && storyItem.media.document.id != draft.editDocumentId) {
                    continue;
                }
                if (storyItem.media.photo != null && storyItem.media.photo.id != draft.editPhotoId) {
                    continue;
                }
                draft.isEditSaved = true;
                return draft;
            }
        }
        return null;
    }

    public void delete(StoryEntry entry) {
        ArrayList<StoryEntry> list = new ArrayList<>(1);
        list.add(entry);
        delete(list);
    }

    public void deleteExpired() {
        final long now = System.currentTimeMillis();
        ArrayList<StoryEntry> list = new ArrayList<>();
        for (int i = 0; i < drafts.size(); ++i) {
            StoryEntry entry = drafts.get(i);
            if (entry != null && (
                entry.isEdit ?
                    (now > entry.editExpireDate) :
                    (now - entry.draftDate > EXPIRATION_PERIOD)
            )) {
                FileLog.d("StoryDraft deleteExpired " + entry.draftId);
                list.add(entry);
            }
        }
        delete(list);
    }

    public void delete(ArrayList<StoryEntry> entries) {
        if (entries == null) {
            return;
        }
        ArrayList<Long> ids = new ArrayList<>();
        for (int i = 0; i < entries.size(); ++i) {
            StoryEntry entry = entries.get(i);
            if (entry != null) {
                FileLog.d("StoryDraft delete " + entry.draftId + " (edit=" + entry.isEdit + (entry.isEdit ? ", storyId=" + entry.editStoryId + ", " + (entry.editDocumentId != 0 ? "documentId=" + entry.editDocumentId : "photoId=" + entry.editPhotoId) + ", expireDate=" + entry.editExpireDate : "") + ", now="+System.currentTimeMillis()+")");
                changed(entry.draftId);
                cancelCopy(entry.draftId);
                ids.add(entry.draftId);
                entry.destroy(true);
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        for (int i = drafts.size() - 1; i >= 0; --i) {
            if (ids.contains(drafts.get(i).draftId)) drafts.remove(i);
        }
        final Owner owner = new Owner();
        final MessagesStorage storage = MessagesStorage.getInstance(currentAccount);
        storage.getStorageQueue().postRunnable(() -> {
            if (!owner.current()) return;
            try {
                SQLiteDatabase database = storage.getDatabase();
                if (database == null) {
                    return;
                }
                database.executeFast("DELETE FROM story_drafts WHERE id IN (" + TextUtils.join(", ", ids) + ")").stepThis().dispose();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });

        NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.storiesDraftsUpdated);
    }

    public void cleanup() {
        ++generation;
        for (CopyJob job : pendingCopies.values()) job.cancel();
        pendingCopies.clear();
        changedDrafts = changedFailed = null;
        loading = loaded = loadingFailed = loadedFailed = false;
        delete(drafts);
    }

    public static class StoryDraft {

        public long id;
        public long date;
        public String thumb;
        public String fullThumb;

        public boolean isVideo;
        public String file;
        public boolean fileDeletable;

        public boolean muted;
        public long left, right;

        public int orientation, invert;
        public int width, height;
        public MediaController.CropState crop;
        public int resultWidth, resultHeight;
        public long duration;

        public final float[] matrixValues = new float[9];
        public int gradientTopColor, gradientBottomColor;

        public String caption;
        public ArrayList<TLRPC.MessageEntity> captionEntities;
        public final ArrayList<TLGen_InputPrivacyRule> privacyRules = new ArrayList<>();
        private static final int AUDIENCE_VERSION_1 = 0x4e475031;
        private StoryPrivacyBottomSheet.StoryPrivacy savedAudience;

        public String paintFilePath;
        public String paintEntitiesFilePath;
        public long averageDuration;
        public ArrayList<VideoEditedInfo.MediaEntity> mediaEntities;
        public List<TLGen_InputDocument> stickers;

        private String filterFilePath;
        private MediaController.SavedFilterState filterState;

        private int period;

        public boolean isEdit;
        public int editStoryId;
        public long editStoryPeerId;
        public long editDocumentId;
        public long editPhotoId;
        public long editExpireDate;

        public boolean isError;
        public TLRPC.TL_error error;

        public String audioPath;
        public TLGen_InputDocument audioDocument;
        public String audioAuthor, audioTitle;
        public long audioDuration;
        public long audioOffset;
        public float audioLeft, audioRight = 1;
        public float audioVolume = 1;

        public String roundPath;
        public String roundThumb;
        public long roundDuration;
        public long roundOffset;
        public float roundLeft;
        public float roundRight;
        public float roundVolume = 1;

        public float videoVolume = 1f;

        public TLGen_InputPeer peer;

        public long botId;
        public String botLang;
        public TLRPC.InputMedia botEdit;

        public CollageLayout collage;
        public ArrayList<VideoEditedInfo.Part> collageParts;

        public StoryDraft(@NonNull StoryEntry entry) {
            this.id = entry.draftId;
            this.date = entry.draftDate;
            this.thumb = entry.draftThumbFile == null ? "" : entry.draftThumbFile.toString();
            this.fullThumb = entry.uploadThumbFile == null ? "" : entry.uploadThumbFile.toString();
            this.isVideo = entry.isVideo;
            this.file = entry.file == null ? "" : entry.file.toString();
            this.fileDeletable = entry.fileDeletable;
            this.isEdit = entry.isEdit;
            this.editStoryPeerId = entry.editStoryPeerId;
            this.editStoryId = entry.editStoryId;
            this.editExpireDate = entry.editExpireDate;
            this.editDocumentId = entry.editDocumentId;
            this.editPhotoId = entry.editPhotoId;
            this.muted = entry.muted;
            this.left = (long) (entry.left * entry.duration);
            this.right = (long) (entry.right * entry.duration);
            this.orientation = entry.orientation;
            this.invert = entry.invert;
            this.width = entry.width;
            this.height = entry.height;
            if (entry.crop != null) {
                crop = entry.crop.clone();
                if (crop.matrix != null) crop.matrix = new android.graphics.Matrix(crop.matrix);
                if (crop.useMatrix != null) crop.useMatrix = new android.graphics.Matrix(crop.useMatrix);
            }
            this.resultWidth = entry.resultWidth;
            this.resultHeight = entry.resultHeight;
            this.duration = entry.duration;
            entry.matrix.getValues(this.matrixValues);
            this.gradientTopColor = entry.gradientTopColor;
            this.gradientBottomColor = entry.gradientBottomColor;
            final CharSequence[] caption = new CharSequence[] { entry.caption };
            this.captionEntities = entry.captionEntitiesAllowed ? MediaDataController.getInstance(entry.currentAccount).getEntities(caption, true) : null;
            this.caption = caption[0] == null ? "" : caption[0].toString();
            if (entry.privacy != null && !entry.privacy.isShare() && (!entry.privacy.matchesRules(entry.privacyRules)
                    || !entry.privacy.selectedUserIdsByGroup.isEmpty())) {
                savedAudience = entry.privacy.snapshot();
            }
            if (entry.privacy != null && !entry.privacy.matchesRules(entry.privacyRules)) {
                this.privacyRules.add(new TLGen_InputPrivacyRule_inputPrivacyValueAllowUsers());
            } else {
                this.privacyRules.addAll(entry.privacyRules);
            }
            this.paintFilePath = entry.paintFile == null ? "" : entry.paintFile.toString();
            this.paintEntitiesFilePath = entry.paintEntitiesFile == null ? "" : entry.paintEntitiesFile.toString();
            this.averageDuration = entry.averageDuration;
            this.mediaEntities = entry.mediaEntities == null ? null : new ArrayList<>(entry.mediaEntities);
            this.stickers = entry.stickers == null ? null : new ArrayList<>(entry.stickers);
            this.filterFilePath = entry.filterFile == null ? "" : entry.filterFile.toString();
            this.filterState = entry.filterState;
            this.period = entry.period;
            this.isError = entry.isError;
            this.error = entry.error;

            this.audioPath = entry.audioPath;
            this.audioDocument = entry.audioDocument;
            this.audioAuthor = entry.audioAuthor;
            this.audioTitle = entry.audioTitle;
            this.audioDuration = entry.audioDuration;
            this.audioOffset = entry.audioOffset;
            this.audioLeft = entry.audioLeft;
            this.audioRight = entry.audioRight;
            this.audioVolume = entry.audioVolume;

            this.roundPath = entry.round == null ? null : entry.round.getAbsolutePath();
            this.roundThumb = entry.roundThumb;
            this.roundDuration = entry.roundDuration;
            this.roundOffset = entry.roundOffset;
            this.roundLeft = entry.roundLeft;
            this.roundRight = entry.roundRight;
            this.roundVolume = entry.roundVolume;

            this.videoVolume = entry.videoVolume;

            this.peer = entry.peer;
            this.botId = entry.botId;
            this.botLang = entry.botLang;
            this.botEdit = entry.editingBotPreview;

            this.collage = entry.collage;
            this.collageParts = VideoEditedInfo.Part.toParts(entry);
        }

        public StoryEntry toEntry() {
            StoryEntry entry = new StoryEntry();
            entry.draftId = id;
            entry.isDraft = true;
            entry.draftDate = date;
            if (!TextUtils.isEmpty(thumb)) {
                entry.draftThumbFile = new File(thumb);
            }
            if (!TextUtils.isEmpty(fullThumb)) {
                entry.uploadThumbFile = new File(fullThumb);
            }
            entry.isVideo = isVideo;
            if (file != null) {
                entry.file = new File(file);
            }
            entry.fileDeletable = fileDeletable;
            entry.muted = muted;
            entry.duration = duration;
            if (duration > 0) {
                entry.left = (float) left / duration;
                entry.right = (float) right / duration;
            } else {
                entry.left = 0;
                entry.right = 1;
            }
            entry.orientation = orientation;
            entry.invert = invert;
            entry.width = width;
            entry.height = height;
            entry.crop = crop;
            entry.resultWidth = resultWidth;
            entry.resultHeight = resultHeight;
            entry.matrix.setValues(matrixValues);
            entry.gradientTopColor = gradientTopColor;
            entry.gradientBottomColor = gradientBottomColor;
            if (caption != null) {
                CharSequence caption = new SpannableString(this.caption);
                if (Theme.chat_msgTextPaint == null) {
                    Theme.createCommonMessageResources();
                }
                caption = Emoji.replaceEmoji(caption, Theme.chat_msgTextPaint.getFontMetricsInt(), true);
                MessageObject.addEntitiesToText(caption, captionEntities, true, false, true, false);
                caption = MessageObject.replaceAnimatedEmoji(caption, captionEntities, Theme.chat_msgTextPaint.getFontMetricsInt());
                entry.caption = caption;
            } else {
                entry.caption = "";
            }
            entry.privacyRules.clear();
            entry.privacyRules.addAll(privacyRules);
            if (savedAudience != null) {
                entry.setPrivacy(savedAudience.snapshot());
            } else if (!privacyRules.isEmpty()) {
                entry.privacy = new StoryPrivacyBottomSheet.StoryPrivacy(entry.privacyRules);
            }
            if (paintFilePath != null) {
                entry.paintFile = new File(paintFilePath);
            }
            if (paintEntitiesFilePath != null) {
                entry.paintEntitiesFile = new File(paintEntitiesFilePath);
            }
            entry.averageDuration = averageDuration;
            entry.mediaEntities = mediaEntities;
            entry.stickers = stickers;
            if (filterFilePath != null) {
                entry.filterFile = new File(filterFilePath);
            }
            entry.filterState = filterState;
            entry.period = period;
            entry.isEdit = isEdit;
            entry.editStoryId = editStoryId;
            entry.editStoryPeerId = editStoryPeerId;
            entry.editExpireDate = editExpireDate;
            entry.editPhotoId = editPhotoId;
            entry.editDocumentId = editDocumentId;
            entry.isError = isError;
            entry.error = error;

            entry.audioPath = audioPath;
            entry.audioDocument = audioDocument;
            entry.audioAuthor = audioAuthor;
            entry.audioTitle = audioTitle;
            entry.audioDuration = audioDuration;
            entry.audioOffset = audioOffset;
            entry.audioLeft = audioLeft;
            entry.audioRight = audioRight;
            entry.audioVolume = audioVolume;

            if (roundPath != null) {
                entry.round = new File(roundPath);
            }
            entry.roundThumb = roundThumb;
            entry.roundDuration = roundDuration;
            entry.roundOffset = roundOffset;
            entry.roundLeft = roundLeft;
            entry.roundRight = roundRight;
            entry.roundVolume = roundVolume;

            entry.videoVolume = videoVolume;

            entry.peer = peer;
            entry.botId = botId;
            entry.botLang = botLang;
            entry.editingBotPreview = botEdit;

            entry.collage = collage;
            entry.collageContent = VideoEditedInfo.Part.toStoryEntries(collageParts);

            return entry;
        }

        public void toStream(AbstractSerializedData stream) {
            stream.writeInt32(0xB16B00B5);
            stream.writeInt64(date);
            stream.writeString(thumb);
            stream.writeBool(isVideo);
            stream.writeString(file);
            stream.writeBool(fileDeletable);
            stream.writeBool(muted);
            stream.writeInt64(left);
            stream.writeInt64(right);
            stream.writeInt32(orientation);
            stream.writeInt32(invert);
            stream.writeInt32(width);
            stream.writeInt32(height);
            stream.writeInt32(resultWidth);
            stream.writeInt32(resultHeight);
            stream.writeInt64(duration);
            for (int i = 0; i < matrixValues.length; ++i) {
                stream.writeFloat(matrixValues[i]);
            }
            stream.writeInt32(gradientTopColor);
            stream.writeInt32(gradientBottomColor);
            stream.writeString(caption);
            stream.writeInt32(0x1cb5c415);
            stream.writeInt32(captionEntities == null ? 0 : captionEntities.size());
            if (captionEntities != null) {
                for (int i = 0; i < captionEntities.size(); ++i) {
                    captionEntities.get(i).serializeToStream(stream);
                }
            }
            stream.writeInt32(0x1cb5c415);
            stream.writeInt32(privacyRules == null ? 0 : privacyRules.size());
            if (privacyRules != null) {
                for (int i = 0; i < privacyRules.size(); ++i) {
                    privacyRules.get(i).serializeToStream(stream);
                }
            }
            stream.writeBool(false);
            stream.writeString(paintFilePath);
            stream.writeInt64(averageDuration);
            stream.writeInt32(0x1cb5c415);
            stream.writeInt32(mediaEntities == null ? 0 : mediaEntities.size());
            if (mediaEntities != null) {
                for (int i = 0; i < mediaEntities.size(); ++i) {
                    mediaEntities.get(i).serializeTo(stream, true);
                }
            }
            stream.writeInt32(0x1cb5c415);
            stream.writeInt32(stickers == null ? 0 : stickers.size());
            if (stickers != null) {
                for (int i = 0; i < stickers.size(); ++i) {
                    stickers.get(i).serializeToStream(stream);
                }
            }
            stream.writeString(filterFilePath == null ? "" : filterFilePath);
            if (filterState == null) {
                stream.writeInt32(0x56730bcc);
            } else {
                stream.writeInt32(0xB16B00B6);
                filterState.serializeToStream(stream);
            }
            stream.writeInt32(period);
            stream.writeInt32(0x1cb5c415);
            stream.writeInt32(0);
            stream.writeBool(isEdit);
            stream.writeInt32(editStoryId);
            stream.writeInt64(editStoryPeerId);
            stream.writeInt64(editExpireDate);
            stream.writeInt64(editPhotoId);
            stream.writeInt64(editDocumentId);
            stream.writeString(paintEntitiesFilePath);
            stream.writeBool(isError);
            if (error == null) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                error.serializeToStream(stream);
            }
            stream.writeString(fullThumb);

            if (audioPath == null) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                stream.writeInt32(TLRPC.TL_documentAttributeAudio.constructor);
                stream.writeString(audioPath);
                if (audioAuthor == null) {
                    stream.writeInt32(TLGen_Null.constructor);
                } else {
                    stream.writeInt32(TLGen_JSONValue_jsonString.constructor);
                    stream.writeString(audioAuthor);
                }
                if (audioTitle == null) {
                    stream.writeInt32(TLGen_Null.constructor);
                } else {
                    stream.writeInt32(TLGen_JSONValue_jsonString.constructor);
                    stream.writeString(audioTitle);
                }
                stream.writeInt64(audioDuration);
                stream.writeInt64(audioOffset);
                stream.writeFloat(audioLeft);
                stream.writeFloat(audioRight);
                stream.writeFloat(audioVolume);
            }

            if (peer != null) {
                peer.serializeToStream(stream);
            } else {
                new TLGen_InputPeer_inputPeerSelf().serializeToStream(stream);
            }

            if (TextUtils.isEmpty(roundPath)) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                stream.writeInt32(TLRPC.TL_documentAttributeVideo.constructor);
                stream.writeString(roundPath);
                stream.writeInt64(roundDuration);
                stream.writeInt64(roundOffset);
                stream.writeFloat(roundLeft);
                stream.writeFloat(roundRight);
                stream.writeFloat(roundVolume);
            }

            stream.writeFloat(videoVolume);

            stream.writeInt64(botId);
            stream.writeString(botLang == null ? "" : botLang);
            if (botEdit == null) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                botEdit.serializeToStream(stream);
            }

            if (collage == null || collage.parts.size() <= 1 || collageParts == null || collageParts.size() <= 1) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                stream.writeInt32(0xdeadbeef);
                stream.writeString(collage.toString());
                for (VideoEditedInfo.Part part : collageParts) {
                    part.serializeToStream(stream);
                }
            }

            if (crop == null) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                crop.serializeToStream(stream);
            }

            if (audioDocument == null) {
                stream.writeInt32(TLGen_Null.constructor);
            } else {
                audioDocument.serializeToStream(stream);
            }
            if (savedAudience != null) {
                stream.writeInt32(AUDIENCE_VERSION_1);
                StoryPrivacySelector.write(stream, savedAudience);
            }
        }

        public int getObjectSize() {
            NativeByteBuffer byteBuffer = new NativeByteBuffer(true);
            toStream(byteBuffer);
            return byteBuffer.length();
        }

        public StoryDraft(@NonNull AbstractSerializedData stream, boolean exception) {
            if (stream.readInt32(exception) != 0xB16B00B5) {
                if (exception) {
                    throw new RuntimeException("StoryDraft parse error");
                } else {
                    return;
                }
            }
            date = stream.readInt64(exception);
            thumb = stream.readString(exception);
            if (thumb != null && thumb.length() == 0) {
                thumb = null;
            }
            isVideo = stream.readBool(exception);
            file = stream.readString(exception);
            if (file != null && file.length() == 0) {
                file = null;
            }
            fileDeletable = stream.readBool(exception);
            muted = stream.readBool(exception);
            left = stream.readInt64(exception);
            right = stream.readInt64(exception);
            orientation = stream.readInt32(exception);
            invert = stream.readInt32(exception);
            width = stream.readInt32(exception);
            height = stream.readInt32(exception);
            resultWidth = stream.readInt32(exception);
            resultHeight = stream.readInt32(exception);
            duration = stream.readInt64(exception);
            for (int i = 0; i < matrixValues.length; ++i) {
                matrixValues[i] = stream.readFloat(exception);
            }
            gradientTopColor = stream.readInt32(exception);
            gradientBottomColor = stream.readInt32(exception);
            caption = stream.readString(exception);
            if (caption != null && caption.length() == 0) {
                caption = null;
            }
            int magic = stream.readInt32(exception);
            if (magic != 0x1cb5c415) {
                if (exception)
                    throw new RuntimeException("Vector magic in StoryDraft parse error (1)");
                return;
            }
            int count = stream.readInt32(exception);
            for (int i = 0; i < count; ++i) {
                if (captionEntities == null) {
                    captionEntities = new ArrayList<>();
                }
                captionEntities.add(TLRPC.MessageEntity.TLdeserialize(stream, stream.readInt32(exception), exception));
            }
            magic = stream.readInt32(exception);
            if (magic != 0x1cb5c415) {
                if (exception)
                    throw new RuntimeException("Vector magic in StoryDraft parse error (2)");
                return;
            }
            count = stream.readInt32(exception);
            privacyRules.clear();
            for (int i = 0; i < count; ++i) {
                privacyRules.add(TLGen_InputPrivacyRule.TLdeserialize(stream, stream.readInt32(exception), exception));
            }
            stream.readBool(exception);
            paintFilePath = stream.readString(exception);
            if (paintFilePath != null && paintFilePath.length() == 0) {
                paintFilePath = null;
            }
            averageDuration = stream.readInt64(exception);
            magic = stream.readInt32(exception);
            if (magic != 0x1cb5c415) {
                if (exception)
                    throw new RuntimeException("Vector magic in StoryDraft parse error (3)");
                return;
            }
            count = stream.readInt32(exception);
            for (int i = 0; i < count; ++i) {
                if (mediaEntities == null) {
                    mediaEntities = new ArrayList<>();
                }
                mediaEntities.add(new VideoEditedInfo.MediaEntity(stream, true, exception));
            }
            magic = stream.readInt32(exception);
            if (magic != 0x1cb5c415) {
                if (exception)
                    throw new RuntimeException("Vector magic in StoryDraft parse error (4)");
                return;
            }
            count = stream.readInt32(exception);
            for (int i = 0; i < count; ++i) {
                if (stickers == null) {
                    stickers = new ArrayList<>();
                }
                stickers.add(TLGen_InputDocument.TLdeserialize(stream, stream.readInt32(exception), exception));
            }
            filterFilePath = stream.readString(exception);
            if (filterFilePath != null && filterFilePath.length() == 0) {
                filterFilePath = null;
            }
            magic = stream.readInt32(exception);
            if (magic == 0x56730bcc) {
                filterState = null;
            } else if (magic == 0xB16B00B6) {
                filterState = new MediaController.SavedFilterState();
                filterState.readParams(stream, exception);
            }
            if (stream.remaining() >= 4) {
                period = stream.readInt32(exception);
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic != 0x1cb5c415) {
                    if (exception)
                        throw new RuntimeException("Vector magic in StoryDraft parse error (5)");
                    return;
                }
                count = stream.readInt32(exception);
            }
            if (stream.remaining() > 0) {
                isEdit = stream.readBool(exception);
                editStoryId = stream.readInt32(exception);
                editStoryPeerId = stream.readInt64(exception);
                editExpireDate = stream.readInt64(exception);
                editPhotoId = stream.readInt64(exception);
                editDocumentId = stream.readInt64(exception);
            }
            if (stream.remaining() > 0) {
                paintEntitiesFilePath = stream.readString(exception);
                if (paintEntitiesFilePath != null && paintEntitiesFilePath.length() == 0) {
                    paintEntitiesFilePath = null;
                }
            }
            if (stream.remaining() > 0) {
                isError = stream.readBool(exception);
                magic = stream.readInt32(exception);
                if (magic == TLGen_Null.constructor) {
                    error = null;
                } else {
                    error = TLRPC.TL_error.TLdeserialize(stream, magic, exception);
                }
                fullThumb = stream.readString(exception);
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic == TLRPC.TL_documentAttributeAudio.constructor) {
                    audioPath = stream.readString(exception);
                    magic = stream.readInt32(exception);
                    if (magic == TLGen_JSONValue_jsonString.constructor) {
                        audioAuthor = stream.readString(exception);
                    }
                    magic = stream.readInt32(exception);
                    if (magic == TLGen_JSONValue_jsonString.constructor) {
                        audioTitle = stream.readString(exception);
                    }
                    audioDuration = stream.readInt64(exception);
                    audioOffset = stream.readInt64(exception);
                    audioLeft = stream.readFloat(exception);
                    audioRight = stream.readFloat(exception);
                    audioVolume = stream.readFloat(exception);
                }
            }
            if (stream.remaining() > 0) {
                peer = TLGen_InputPeer.TLdeserialize(stream, stream.readInt32(exception), exception);
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic == TLRPC.TL_documentAttributeVideo.constructor) {
                    roundPath = stream.readString(exception);
                    roundDuration = stream.readInt64(exception);
                    roundOffset = stream.readInt64(exception);
                    roundLeft = stream.readFloat(exception);
                    roundRight = stream.readFloat(exception);
                    roundVolume = stream.readFloat(exception);
                }
            }
            if (stream.remaining() > 0) {
                videoVolume = stream.readFloat(exception);
            }
            if (stream.remaining() > 0) {
                botId = stream.readInt64(exception);
                botLang = stream.readString(exception);
                magic = stream.readInt32(exception);
                if (magic != TLGen_Null.constructor) {
                    botEdit = TLRPC.InputMedia.TLdeserialize(stream, magic, exception);
                }
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic == 0xdeadbeef) {
                    collage = new CollageLayout(stream.readString(exception));
                    collageParts = new ArrayList<>();
                    for (int i = 0; i < collage.parts.size(); ++i) {
                        VideoEditedInfo.Part part = new VideoEditedInfo.Part();
                        part.readParams(stream, exception);
                        part.part = collage.parts.get(i);
                        collageParts.add(part);
                    }
                }
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic == MediaController.CropState.constructor) {
                    crop = new MediaController.CropState();
                    crop.readParams(stream, exception);
                }
            }
            if (stream.remaining() > 0) {
                magic = stream.readInt32(exception);
                if (magic == TLGen_InputDocument_inputDocument.constructor) {
                    audioDocument = TLGen_InputDocument.TLdeserialize(stream, magic, exception);
                }
            }
            if (stream.remaining() >= 4 && stream.readInt32(false) == AUDIENCE_VERSION_1) {
                try {
                    savedAudience = StoryPrivacySelector.read(stream);
                } catch (RuntimeException error) {
                    savedAudience = StoryPrivacySelector.requireSelection();
                }
            }
        }
    }
}
