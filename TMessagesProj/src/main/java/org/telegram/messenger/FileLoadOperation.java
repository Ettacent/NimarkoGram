/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.os.SystemClock;

import org.telegram.messenger.utils.ImmutableByteArrayOutputStream;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLMethod;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.Vector;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.tlgen.*;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Storage.CacheModel;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipException;

public class FileLoadOperation {
    private final boolean FULL_LOGS = false;
    private final static int FINISH_CODE_DEFAULT = 0;
    private final static int FINISH_CODE_FILE_ALREADY_EXIST = 1;
    public boolean preFinished;

    FileLoadOperationStream stream;
    private FileLoader.StreamRegistration streamRegistration;
    boolean streamPriority;
    long streamOffset;

    public static volatile DispatchQueue2 filesQueue = new DispatchQueue2("writeFileQueue");
    public static ImmutableByteArrayOutputStream filesQueueByteBuffer;
    private boolean forceSmallChunk;
    private boolean useDownloadByteBudget;
    private int downloadByteBudget;
    private int downloadConnectionsCount = 2;
    private boolean paceDocumentRequests;
    private DownloadRequestPacer downloadRequestPacer;
    private final Runnable pacedDownloadRequest = () -> {
        if (this.state == stateDownloading && !this.paused) {
            startDownloadRequest(-1);
        }
    };
    private LocalFileTask fileWriteRunnable;
    public boolean isStory;
    private boolean isVideoDocument;

    public volatile boolean caughtPremiumFloodWait;
    public boolean premiumFloodWaitForced;
    public void setStream(FileLoadOperationStream stream, boolean streamPriority, long streamOffset) {
        setStream(stream, streamPriority, streamOffset, null);
    }

    void setStream(FileLoadOperationStream stream, boolean streamPriority, long streamOffset, FileLoader.StreamRegistration registration) {
        synchronized (this) {
            if (registration != null && !registration.isAttachedTo(this)) return;
            this.stream = stream;
            this.streamRegistration = registration;
            this.streamOffset = streamOffset;
            this.streamPriority = streamPriority;
        }
        if (!postLocalFileTask(new LocalFileTask(() -> {
            if (registration != null && !registration.isAttachedTo(this)) return;
            addStreamListener(stream, registration);
            if (registration != null && !registration.isAttachedTo(this)) return;
            if (streamListeners != null && !streamListeners.isEmpty()) {
                Utilities.stageQueue.cancelRunnable(cancelAfterNoStreamListeners);
            }
            if (stream != null && state != stateDownloading && state != stateIdle) {
                stream.newDataAvailable();
            }
        }), true, 0)) onFail(false, 0);
    }

    public int getPositionInQueue() {
        return getQueue().getPosition(this);
    }

    public boolean checkPrefixPreloadFinished() {
        if (preloadPrefixSize > 0 && downloadedBytes > preloadPrefixSize) {
            long minStart = Long.MAX_VALUE;
            ArrayList<Range> array = notLoadedBytesRanges;
            if (array == null) {
                return true;
            }
            try {
                for (int b = 0; b < array.size(); b++) {
                    Range range = array.get(b);
                    minStart = Math.min(minStart, range.start);
                }
            } catch (Throwable e) {
                FileLog.e(e);
                return true;
            }
            if (minStart > preloadPrefixSize) {
                return true;
            }
        }
        return false;
    }

    protected static class RequestInfo {
        public int requestToken;
        public long requestStartTime;
        public int chunkSize;
        public int connectionType;
        private long offset;
        private TLGen_upload_File_file response;
        private TLGen_upload_WebFile responseWeb;
        private TLGen_upload_CdnFile_cdnFile responseCdn;
        private boolean forceSmallChunk;
        private boolean isCdn;
        public boolean cancelling, cancelled;
        public Runnable whenCancelled;
    }

    public static class Range {
        private final long start;
        private final long end;

        private Range(long s, long e) {
            start = s;
            end = e;
        }

        @Override
        public String toString() {
            return "Range{" +
                    "start=" + start +
                    ", end=" + end +
                    '}';
        }
    }

    private static final Object lockObject = new Object();

    private static class PreloadRange {
        private long fileOffset;
        private long length;

        private PreloadRange(long o, long l) {
            fileOffset = o;
            length = l;
        }
    }

    private ArrayList<FileLoadOperationStream> streamListeners;
    private final IdentityHashMap<FileLoadOperationStream, FileLoader.StreamRegistration> streamListenerRegistrations = new IdentityHashMap<>();

    private final static int stateIdle = 0;
    private final static int stateDownloading = 1;
    private final static int stateFailed = 2;
    private final static int stateFinished = 3;
    private final static int stateCanceled = 4;
    private final static int stateCancelling = 5;

    private int downloadChunkSize = 1024 * 32;
    private int downloadChunkSizeBig = 1024 * 128;
    private static final int CDN_PART_SIZE = 1024 * 128;
    private int maxDownloadRequests = 4;
    private int maxDownloadRequestsBig = 4;
    private int bigFileSizeFrom = 10 * 1024 * 1024;
    private boolean wsBypassDownloadProfile;
    private int transportRecoveryAttempts;
    private int transportRecoverySuccessesRemaining;
    private boolean transportSafeWindowLocked;
    private static final int MAX_TRANSPORT_RECOVERY_ATTEMPTS = 2;
    private static final int TRANSPORT_RECOVERY_SUCCESS_CHUNKS = 4;

    private int downloadChunkSizeAnimation = 1024 * 128;
    private int maxDownloadRequestsAnimation = 4;

    private final static int preloadMaxBytes = 2 * 1024 * 1024;

    private String fileName;
    private String storeFileName;
    boolean needsUniqueDocumentName;
    FilePathDatabase.PathData existingPathData;

    private HashMap<Long, PreloadRange> preloadedBytesRanges;
    private HashMap<Long, Integer> requestedPreloadedBytesRanges;
    private RandomAccessFile preloadStream;
    private int preloadStreamFileOffset;
    private int totalPreloadedBytes;
    private boolean isPreloadVideoOperation;
    private boolean preloadFinished;
    private File cacheFilePreload;
    private boolean supportsPreloading;
    private long nextPreloadDownloadOffset;
    private long nextAtomOffset;
    private long foundMoovSize;
    private long preloadNotRequestedBytesCount;
    private int moovFound;
    private byte[] preloadTempBuffer = new byte[24];
    private int preloadTempBufferCount;
    private int preloadPrefixSize;

    private boolean nextPartWasPreloaded;

    protected long lastProgressUpdateTime;

    private ArrayList<Range> notLoadedBytesRanges;
    private volatile ArrayList<Range> notLoadedBytesRangesCopy;
    private ArrayList<Range> notRequestedBytesRanges;
    private long requestedBytesCount;

    public int currentAccount;
    private boolean started;
    private int datacenterId;
    private int initialDatacenterId;
    private long documentId;
    protected TLGen_InputFileLocation location;
    private TLGen_InputWebFileLocation webLocation;
    private WebFile webFile;
    private volatile int state = stateIdle;
    private volatile boolean paused;
    private long downloadedBytes;
    public long totalBytesCount;
    private long bytesCountPadding;
    private long streamStartOffset;
    private long streamPriorityStartOffset;
    private RequestInfo priorityRequestInfo;
    private FileLoadOperationDelegate delegate;
    private byte[] key;
    private byte[] iv;
    private int currentDownloadChunkSize;
    private int currentMaxDownloadRequests;
    private static final int LOW_BANDWIDTH_REQUESTS = 4;
    private static final int LOW_BANDWIDTH_CHUNK = 128 * 1024;
    private boolean lowBandwidth;
    private int requestsCount;
    private int renameRetryCount;
    private static int globalRequestPointer;

    private boolean encryptFile;
    private boolean allowDisordererFileSave;

    public Object parentObject;

    private HashMap<Long, TLGen_FileHash> cdnHashes;

    private boolean isStream;

    private byte[] encryptKey;
    private byte[] encryptIv;

    private boolean isCdn;
    private byte[] cdnIv;
    private byte[] cdnKey;
    private byte[] cdnToken;
    private int cdnDatacenterId;
    private volatile boolean reuploadingCdn;
    protected boolean requestingReference;
    private boolean requestedReference;
    private volatile boolean requestingCdnOffsets;

    private interface CdnAuxCallback {
        void run(CdnAuxRequest request, TLObject response, TLRPC.TL_error error);
    }

    private static final class CdnAuxRequest {
        final boolean hashes;
        final int account;
        final int datacenterId;
        final long generation;
        final long epoch;
        final TLMethod<?> payload;
        final CdnAuxCallback callback;
        int token;
        boolean completed;
        boolean retired;

        CdnAuxRequest(boolean hashes, int account, int datacenterId, long generation, long epoch,
                      TLMethod<?> payload, CdnAuxCallback callback) {
            this.hashes = hashes;
            this.account = account;
            this.datacenterId = datacenterId;
            this.generation = generation;
            this.epoch = epoch;
            this.payload = payload;
            this.callback = callback;
        }
    }

    private final Object cdnAuxLock = new Object();
    private long cdnAuxGeneration;
    private long cdnAuxEpoch;
    private boolean cdnAuxTerminal;
    private CdnAuxRequest cdnHashRequest;
    private CdnAuxRequest cdnReuploadRequest;

    public final ArrayList<Integer> uiRequestTokens = new ArrayList<>();
    public ArrayList<RequestInfo> requestInfos;
    private ArrayList<RequestInfo> cancelledRequestInfos;
    private ArrayList<RequestInfo> delayedRequestInfos;

    private File cacheFileTemp;
    private File cacheFileGzipTemp;
    private File cacheFileFinal;
    private File cacheIvTemp;
    private File cacheFileParts;
    private volatile boolean cacheFileFinalReady;
    private volatile boolean localFilePublished;
    private boolean localSourceWasCompressed;

    private String ext;
    private RandomAccessFile fileOutputStream;
    private RandomAccessFile fiv;
    private RandomAccessFile filePartsStream;
    private File storePath;
    private File tempPath;
    private boolean isForceRequest;
    private int priority;
    private FilePathDatabase.FileMeta fileMetadata;

    private final HashSet<String> localFileLeases = new HashSet<>();
    private final Object localFileIoLock = new Object();
    private long localFileGeneration;
    private int localFileTasks;
    private boolean localFilesTerminal;
    private volatile boolean localFileRetryPending;
    private final ArrayList<Runnable> localFileDrainedCallbacks = new ArrayList<>();
    private boolean localFileDrainPosted;

    private synchronized void beginLocalFileUse() {
        localFileGeneration++;
        localFilesTerminal = false;
        localFileRetryPending = false;
        localFilePublished = false;
        localSourceWasCompressed = ungzip;
        resetCdnAuxRequests(localFileGeneration, true);
    }

    synchronized long getLocalFileGeneration() {
        return localFileGeneration;
    }

    protected boolean isRequestOwnerCurrent() {
        return true;
    }

    protected final void retireCdnAuxRequests() {
        resetCdnAuxRequests(-1, false);
    }

    private void retireCdnAuxRequests(long generation) {
        resetCdnAuxRequests(generation, false);
    }

    private void resetCdnAuxRequests(long generation, boolean starting) {
        final CdnAuxRequest hashes, reupload;
        final int hashToken, reuploadToken;
        synchronized (cdnAuxLock) {
            if (!starting && generation >= 0 && generation != cdnAuxGeneration) return;
            if (starting) cdnAuxGeneration = generation;
            cdnAuxEpoch++;
            cdnAuxTerminal = !starting;
            hashes = cdnHashRequest;
            reupload = cdnReuploadRequest;
            hashToken = retireCdnAuxRequestLocked(hashes);
            reuploadToken = retireCdnAuxRequestLocked(reupload);
            cdnHashRequest = cdnReuploadRequest = null;
            requestingCdnOffsets = reuploadingCdn = false;
        }
        if (hashes != null) cancelCdnAuxToken(hashes.account, hashToken);
        if (reupload != null) cancelCdnAuxToken(reupload.account, reuploadToken);
    }

    private int retireCdnAuxRequestLocked(CdnAuxRequest request) {
        if (request == null) return 0;
        request.retired = true;
        int token = request.token;
        request.token = 0;
        return token;
    }

    private boolean isCdnAuxSlotCurrentLocked(CdnAuxRequest request) {
        return !request.retired && !cdnAuxTerminal && request.generation == cdnAuxGeneration
                && request.epoch == cdnAuxEpoch
                && (request.hashes ? cdnHashRequest == request : cdnReuploadRequest == request);
    }

    private boolean isCdnAuxScopeCurrent(CdnAuxRequest request) {
        if (currentAccount != request.account || !isLocalFileUseCurrent(request.generation)
                || !isRequestOwnerCurrent() || (state != stateDownloading && state != stateCancelling)) return false;
        synchronized (cdnAuxLock) {
            return !request.retired && !cdnAuxTerminal && request.generation == cdnAuxGeneration
                    && request.epoch == cdnAuxEpoch;
        }
    }

    private boolean finishCdnAuxRequest(CdnAuxRequest request) {
        synchronized (cdnAuxLock) {
            if (!isCdnAuxSlotCurrentLocked(request)) return false;
            clearCdnAuxSlotLocked(request);
            return true;
        }
    }

    private void clearCdnAuxSlotLocked(CdnAuxRequest request) {
        if (request.hashes && cdnHashRequest == request) {
            cdnHashRequest = null;
            requestingCdnOffsets = false;
        } else if (!request.hashes && cdnReuploadRequest == request) {
            cdnReuploadRequest = null;
            reuploadingCdn = false;
        }
    }

    private void discardCdnAuxRequest(CdnAuxRequest request) {
        final int token;
        synchronized (cdnAuxLock) {
            token = retireCdnAuxRequestLocked(request);
            clearCdnAuxSlotLocked(request);
        }
        cancelCdnAuxToken(request.account, token);
    }

    private void cancelCdnAuxToken(int account, int token) {
        if (token == 0) return;
        Runnable cancel = () -> ConnectionsManager.native_cancelRequest(account, token, true);
        try {
            if (Utilities.stageQueue.postRunnable(cancel)) return;
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
        cancel.run();
    }

    private void failCdnAuxRequest(CdnAuxRequest request) {
        final int token;
        synchronized (cdnAuxLock) {
            if (request.completed || !isCdnAuxSlotCurrentLocked(request)) return;
            token = retireCdnAuxRequestLocked(request);
            clearCdnAuxSlotLocked(request);
        }
        cancelCdnAuxToken(request.account, token);
        synchronized (localFileIoLock) {
            if (isLocalFileUseCurrent(request.generation)
                    && (state == stateDownloading || state == stateCancelling)) onFail(false, 0);
        }
    }

    private void sendCdnAuxRequest(boolean hashes, TLMethod<?> payload, CdnAuxCallback callback) {
        final long generation = getLocalFileGeneration();
        if (!isRequestOwnerCurrent() || !isLocalFileUseCurrent(generation)
                || (state != stateDownloading && state != stateCancelling)) return;
        final CdnAuxRequest request;
        synchronized (cdnAuxLock) {
            if (cdnAuxTerminal || generation != cdnAuxGeneration
                    || (hashes ? requestingCdnOffsets : reuploadingCdn)) return;
            request = new CdnAuxRequest(hashes, currentAccount, datacenterId, generation, cdnAuxEpoch, payload, callback);
            if (hashes) {
                cdnHashRequest = request;
                requestingCdnOffsets = true;
            } else {
                cdnReuploadRequest = request;
                reuploadingCdn = true;
            }
        }
        LocalFileTask admission = new LocalFileTask(() -> admitCdnAuxRequest(request));
        if (Thread.currentThread() == Utilities.stageQueue) admission.run();
        else if (!postLocalFileTask(admission, true, 0)) failCdnAuxRequest(request);
    }

    private void admitCdnAuxRequest(CdnAuxRequest request) {
        if (!isCdnAuxScopeCurrent(request)) {
            discardCdnAuxRequest(request);
            return;
        }
        try {
            int token = ConnectionsManager.getInstance(request.account).sendRequestSync(request.payload, (response, error) -> {
                new LocalFileTask(() -> receiveCdnAuxResponse(request, response, error)).run();
            }, null, null, 0, request.datacenterId, ConnectionsManager.ConnectionTypeGeneric, true);
            boolean current = isCdnAuxScopeCurrent(request);
            boolean cancel = false, failed = false;
            synchronized (cdnAuxLock) {
                if (!request.completed) {
                    if (token > 0 && current && isCdnAuxSlotCurrentLocked(request)) {
                        request.token = token;
                    } else {
                        failed = token <= 0 && isCdnAuxSlotCurrentLocked(request);
                        if (!failed) {
                            retireCdnAuxRequestLocked(request);
                            clearCdnAuxSlotLocked(request);
                        }
                        cancel = token > 0;
                    }
                }
            }
            if (cancel) cancelCdnAuxToken(request.account, token);
            if (failed) failCdnAuxRequest(request);
        } catch (Exception e) {
            FileLog.e(e);
            failCdnAuxRequest(request);
        }
    }

    private void receiveCdnAuxResponse(CdnAuxRequest request, TLObject response, TLRPC.TL_error error) {
        boolean current = isCdnAuxScopeCurrent(request);
        synchronized (cdnAuxLock) {
            if (request.completed) return;
            request.completed = true;
            request.token = 0;
            if (!current || !isCdnAuxSlotCurrentLocked(request)) {
                retireCdnAuxRequestLocked(request);
                clearCdnAuxSlotLocked(request);
                return;
            }
        }
        synchronized (localFileIoLock) {
            if (isCdnAuxScopeCurrent(request)) request.callback.run(request, response, error);
            else discardCdnAuxRequest(request);
        }
    }

    synchronized void beginLocalFileAdmission() {
        localFileTasks++;
    }

    synchronized void endLocalFileAdmission() {
        localFileTasks--;
        releaseLocalFilesIfIdle();
    }

    private synchronized boolean isLocalFileUseCurrent(long generation) {
        return localFileGeneration == generation && !localFilesTerminal;
    }

    private synchronized void leaseLocalFile(File file) {
        if (file != null) {
            String path = file.getAbsolutePath();
            if (localFileLeases.add(path)) AutoDeleteMediaTask.lockFile(path, this);
        }
    }

    private synchronized void finishLocalFileUse(long generation) {
        if (generation != localFileGeneration) return;
        localFilesTerminal = true;
        releaseLocalFilesIfIdle();
    }

    private synchronized void releaseLocalFilesIfIdle() {
        if (!localFilesTerminal || localFileTasks != 0) return;
        for (String path : localFileLeases) AutoDeleteMediaTask.unlockFile(path, this);
        localFileLeases.clear();
        scheduleLocalFileDrained();
    }

    void whenLocalFileWorkDrained(Runnable callback) {
        if (callback == null) return;
        synchronized (this) {
            localFileDrainedCallbacks.add(callback);
            releaseLocalFilesIfIdle();
        }
    }

    private boolean localFileWorkDrained() {
        return localFilesTerminal && localFileTasks == 0 && localFileLeases.isEmpty()
                && fileOutputStream == null && preloadStream == null
                && fiv == null && filePartsStream == null;
    }

    private void scheduleLocalFileDrained() {
        if (localFileDrainPosted || localFileDrainedCallbacks.isEmpty() || !localFileWorkDrained()) return;
        localFileDrainPosted = true;
        final long generation = localFileGeneration;
        Runnable notify = () -> {
            final ArrayList<Runnable> callbacks;
            synchronized (FileLoadOperation.this) {
                localFileDrainPosted = false;
                if (generation != localFileGeneration || !localFileWorkDrained()) {
                    releaseLocalFilesIfIdle();
                    return;
                }
                callbacks = new ArrayList<>(localFileDrainedCallbacks);
                localFileDrainedCallbacks.clear();
            }
            for (Runnable callback : callbacks) {
                try {
                    callback.run();
                } catch (RuntimeException e) {
                    FileLog.e(e);
                }
            }
        };
        try {
            if (Utilities.stageQueue.postRunnable(notify)) return;
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
        try {
            if (Utilities.globalQueue.postRunnable(notify)) return;
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
        new Thread(notify, "fileLoadDrain").start();
    }

    private final class LocalFileTask implements Runnable {
        private final Runnable action;
        private boolean started;
        private boolean finished;

        LocalFileTask(Runnable action) {
            this.action = action;
            synchronized (FileLoadOperation.this) {
                localFileTasks++;
            }
        }

        @Override
        public void run() {
            synchronized (FileLoadOperation.this) {
                if (started || finished) return;
                started = true;
            }
            try {
                action.run();
            } finally {
                synchronized (FileLoadOperation.this) {
                    finished = true;
                    localFileTasks--;
                    releaseLocalFilesIfIdle();
                }
            }
        }

        void cancelPending() {
            synchronized (FileLoadOperation.this) {
                if (started || finished) return;
                finished = true;
                localFileTasks--;
                releaseLocalFilesIfIdle();
            }
        }
    }

    private boolean postLocalFileTask(LocalFileTask task, boolean stage, long delay) {
        try {
            if (stage ? Utilities.stageQueue.postRunnable(task, delay) : filesQueue.postRunnable(task, delay)) {
                return true;
            }
        } catch (RuntimeException e) {
            FileLog.e(e);
        }
        task.cancelPending();
        return false;
    }

    private boolean addStreamListener(FileLoadOperationStream listener, FileLoader.StreamRegistration registration) {
        synchronized (this) {
            if (registration != null && !registration.isAttachedTo(this)) return false;
            FileLoader.StreamRegistration current = streamListenerRegistrations.get(listener);
            if (registration == null && current != null && current.isAttachedTo(this)) return false;
            if (streamListeners == null) streamListeners = new ArrayList<>();
            boolean added = listener != null && !streamListeners.contains(listener);
            if (listener != null) {
                if (added) streamListeners.add(listener);
                streamListenerRegistrations.put(listener, registration);
            }
            if (!streamListeners.isEmpty()) {
                leaseLocalFile(cacheFileTemp);
                leaseLocalFile(cacheFileFinal);
            }
            return added;
        }
    }

    private void closePartsStream(RandomAccessFile partsStream) {
        synchronized (this) {
            try {
                partsStream.close();
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private void failLocalFileFinalization(long generation) {
        Runnable failed = () -> {
            if (isLocalFileUseCurrent(generation) && state == stateFinished) onFail(false, 0);
        };
        if (!postLocalFileTask(new LocalFileTask(failed), true, 0)) failed.run();
    }

    private boolean ungzip;

    private int currentType;
    public FilePathDatabase.PathData pathSaveData;
    private long startTime;
    private FileLoaderPriorityQueue priorityQueue;

    public interface FileLoadOperationDelegate {
        void didPreFinishLoading(FileLoadOperation operation, File finalFile);
        void didFinishLoadingFile(FileLoadOperation operation, File finalFile);
        void didFailedLoadingFile(FileLoadOperation operation, int state);
        void didChangedLoadProgress(FileLoadOperation operation, long uploadedSize, long totalSize);
        void saveFilePath(FilePathDatabase.PathData pathSaveData, File cacheFileFinal);
        boolean hasAnotherRefOnFile(String path);
        boolean isLocallyCreatedFile(String path);
        default FilePathDatabase.ExistingFileUse existingFileUse(String path) {
            if (isLocallyCreatedFile(path)) return FilePathDatabase.ExistingFileUse.LOCAL;
            return hasAnotherRefOnFile(path) ? FilePathDatabase.ExistingFileUse.MAPPED : FilePathDatabase.ExistingFileUse.UNMAPPED;
        }
    }

    private void updateParams() {
        int boost = app.nimarkogram.messenger.AppConfig.downloadSpeedBoost;
        boolean telegramRequestsLargeChunks = preloadPrefixSize > 0
                || MessagesController.getInstance(currentAccount).config.getfileExperimentalParams.get();
        try {
            wsBypassDownloadProfile =
                    app.nimarkogram.messenger.distribution.ClientRelays.running();
        } catch (Throwable ignored) {
            wsBypassDownloadProfile = false;
        }
        app.nimarkogram.messenger.DownloadSpeedPolicy.Profile profile =
                app.nimarkogram.messenger.DownloadSpeedPolicy.resolve(
                        boost, telegramRequestsLargeChunks, wsBypassDownloadProfile);
        downloadChunkSizeBig = profile.chunkSize;
        maxDownloadRequests = profile.maxRequests;
        maxDownloadRequestsBig = profile.maxRequests;

        lowBandwidth = app.nimarkogram.messenger.AppConfig.slowNetworkMode;
        if (lowBandwidth) {
            downloadChunkSizeBig = LOW_BANDWIDTH_CHUNK;
            maxDownloadRequests = maxDownloadRequestsBig = LOW_BANDWIDTH_REQUESTS;
        } else if (isStory) {
            downloadChunkSizeBig = 1024 * 128;
            maxDownloadRequestsBig = 8;
        }
    }

    public FileLoadOperation(ImageLocation imageLocation, Object parent, String extension, long size) {
        updateParams();
        parentObject = parent;
        isStory = parentObject instanceof TL_stories.TL_storyItem;
        fileMetadata = FileLoader.getFileMetadataFromParent(currentAccount, parentObject);
        isStream = imageLocation.imageType == FileLoader.IMAGE_TYPE_ANIMATION;
        if (imageLocation.isEncrypted()) {
            location = new TLGen_InputFileLocation_inputEncryptedFileLocation();
            location.id = imageLocation.location.volume_id;
            location.volume_id = imageLocation.location.volume_id;
            location.local_id = imageLocation.location.local_id;
            location.access_hash = imageLocation.access_hash;
            iv = new byte[32];
            System.arraycopy(imageLocation.iv, 0, iv, 0, iv.length);
            key = imageLocation.key;
        } else if (imageLocation.photoPeer != null) {
            TLGen_InputFileLocation_inputPeerPhotoFileLocation inputPeerPhotoFileLocation = new TLGen_InputFileLocation_inputPeerPhotoFileLocation();
            inputPeerPhotoFileLocation.id = imageLocation.location.volume_id;
            inputPeerPhotoFileLocation.volume_id = imageLocation.location.volume_id;
            inputPeerPhotoFileLocation.local_id = imageLocation.location.local_id;
            inputPeerPhotoFileLocation.photo_id = imageLocation.photoId;
            inputPeerPhotoFileLocation.big = imageLocation.photoPeerType == ImageLocation.TYPE_BIG;
            inputPeerPhotoFileLocation.peer = imageLocation.photoPeer;
            location = inputPeerPhotoFileLocation;
        } else if (imageLocation.stickerSet != null) {
            TLGen_InputFileLocation_inputStickerSetThumb inputStickerSetThumb = new TLGen_InputFileLocation_inputStickerSetThumb();
            inputStickerSetThumb.id = imageLocation.location.volume_id;
            inputStickerSetThumb.volume_id = imageLocation.location.volume_id;
            inputStickerSetThumb.local_id = imageLocation.location.local_id;
            inputStickerSetThumb.thumb_version = imageLocation.thumbVersion;
            inputStickerSetThumb.stickerset = imageLocation.stickerSet;
            location = inputStickerSetThumb;
        } else if (imageLocation.thumbSize != null) {
            if (imageLocation.photoId != 0) {
                location = new TLGen_InputFileLocation_inputPhotoFileLocation();
                location.id = imageLocation.photoId;
                location.volume_id = imageLocation.location.volume_id;
                location.local_id = imageLocation.location.local_id;
                location.access_hash = imageLocation.access_hash;
                location.file_reference = imageLocation.file_reference;
                location.thumb_size = imageLocation.thumbSize;
                if (imageLocation.imageType == FileLoader.IMAGE_TYPE_ANIMATION) {
                    allowDisordererFileSave = true;
                }
            } else {
                location = new TLGen_InputFileLocation_inputDocumentFileLocation();
                documentId = location.id = imageLocation.documentId;
                location.volume_id = imageLocation.location.volume_id;
                location.local_id = imageLocation.location.local_id;
                location.access_hash = imageLocation.access_hash;
                location.file_reference = imageLocation.file_reference;
                location.thumb_size = imageLocation.thumbSize;
            }
            if (location.file_reference == null) {
                location.file_reference = new byte[0];
            }
        } else {
            location = new TLGen_InputFileLocation_inputFileLocation();
            location.volume_id = imageLocation.location.volume_id;
            location.local_id = imageLocation.location.local_id;
            location.secret = imageLocation.access_hash;
            location.file_reference = imageLocation.file_reference;
            if (location.file_reference == null) {
                location.file_reference = new byte[0];
            }
            allowDisordererFileSave = true;
        }
        ungzip = imageLocation.imageType == FileLoader.IMAGE_TYPE_LOTTIE || imageLocation.imageType == FileLoader.IMAGE_TYPE_SVG;
        initialDatacenterId = datacenterId = imageLocation.dc_id;
        currentType = ConnectionsManager.FileTypePhoto;
        totalBytesCount = size;
        ext = extension != null ? extension : "jpg";
    }

    public FileLoadOperation(SecureDocument secureDocument) {
        updateParams();
        location = new TLGen_InputFileLocation_inputSecureFileLocation();
        location.id = secureDocument.secureFile.id;
        location.access_hash = secureDocument.secureFile.access_hash;
        datacenterId = secureDocument.secureFile.dc_id;
        totalBytesCount = secureDocument.secureFile.size;
        allowDisordererFileSave = true;
        currentType = ConnectionsManager.FileTypeFile;
        ext = ".jpg";
    }

    public FileLoadOperation(int instance, WebFile webDocument) {
        updateParams();
        currentAccount = instance;
        webFile = webDocument;
        webLocation = webDocument.location;
        totalBytesCount = webDocument.size;
        initialDatacenterId = datacenterId = MessagesController.getInstance(currentAccount).webFileDatacenterId;
        String defaultExt = FileLoader.getMimeTypePart(webDocument.mime_type);
        if (webDocument.mime_type.startsWith("image/")) {
            currentType = ConnectionsManager.FileTypePhoto;
        } else if (webDocument.mime_type.equals("audio/ogg")) {
            currentType = ConnectionsManager.FileTypeAudio;
        } else if (webDocument.mime_type.startsWith("video/")) {
            currentType = ConnectionsManager.FileTypeVideo;
        } else {
            currentType = ConnectionsManager.FileTypeFile;
        }
        allowDisordererFileSave = true;
        ext = ImageLoader.getHttpUrlExtension(webDocument.url, defaultExt);
    }

    public FileLoadOperation(TLRPC.Document documentLocation, Object parent) {
        isVideoDocument = MessageObject.isVideoDocument(documentLocation);
        paceDocumentRequests = documentLocation != null && !MessageObject.isAnyKindOfStickerOrEmoji(documentLocation) &&
                !"application/x-tgwallpattern".equals(documentLocation.mime_type);
        updateParams();
        try {
            parentObject = parent;
            isStory = parentObject instanceof TL_stories.TL_storyItem;
            fileMetadata = FileLoader.getFileMetadataFromParent(currentAccount, parentObject);
            if (documentLocation instanceof TLRPC.TL_documentEncrypted) {
                location = new TLGen_InputFileLocation_inputEncryptedFileLocation();
                location.id = documentLocation.id;
                location.access_hash = documentLocation.access_hash;
                initialDatacenterId = datacenterId = documentLocation.dc_id;
                iv = new byte[32];
                System.arraycopy(documentLocation.iv, 0, iv, 0, iv.length);
                key = documentLocation.key;
            } else if (documentLocation instanceof TLRPC.TL_document) {
                location = new TLGen_InputFileLocation_inputDocumentFileLocation();
                documentId = location.id = documentLocation.id;
                location.access_hash = documentLocation.access_hash;
                location.file_reference = documentLocation.file_reference;
                location.thumb_size = "";
                if (location.file_reference == null) {
                    location.file_reference = new byte[0];
                }
                initialDatacenterId = datacenterId = documentLocation.dc_id;
                allowDisordererFileSave = true;
                for (int a = 0, N = documentLocation.attributes.size(); a < N; a++) {
                    if (documentLocation.attributes.get(a) instanceof TLRPC.TL_documentAttributeVideo) {
                        supportsPreloading = true;
                        preloadPrefixSize = documentLocation.attributes.get(a).preload_prefix_size;
                        break;
                    }
                }
                if (isStory && supportsPreloading && preloadPrefixSize <= 0) {
                    preloadPrefixSize = 512 * 1024;
                }
            }
            ungzip = "application/x-tgsticker".equals(documentLocation.mime_type) || "application/x-tgwallpattern".equals(documentLocation.mime_type);
            totalBytesCount = documentLocation.size;
            if (key != null) {
                int toAdd = 0;
                if (totalBytesCount % 16 != 0) {
                    bytesCountPadding = 16 - totalBytesCount % 16;
                    totalBytesCount += bytesCountPadding;
                }
            }
            ext = FileLoader.getDocumentFileName(documentLocation);
            int idx;
            if (ext == null || (idx = ext.lastIndexOf('.')) == -1) {
                ext = "";
            } else {
                ext = ext.substring(idx);
            }
            if ("audio/ogg".equals(documentLocation.mime_type)) {
                currentType = ConnectionsManager.FileTypeAudio;
            } else if (FileLoader.isVideoMimeType(documentLocation.mime_type)) {
                currentType = ConnectionsManager.FileTypeVideo;
            } else {
                currentType = ConnectionsManager.FileTypeFile;
            }
            if (ext.length() <= 1) {
                ext = FileLoader.getExtensionByMimeType(documentLocation.mime_type);
            }
        } catch (Exception e) {
            FileLog.e(e);
            onFail(true, 0);
        }
    }

    public void setEncryptFile(boolean value) {
        encryptFile = value;
        if (encryptFile) {
            allowDisordererFileSave = false;
        }
    }

    public int getDatacenterId() {
        return initialDatacenterId;
    }

    public void setForceRequest(boolean forceRequest) {
        isForceRequest = forceRequest;
    }

    public boolean isForceRequest() {
        return isForceRequest;
    }

    public void setPriority(int value) {
        priority = value;
    }

    public int getPriority() {
        return priority;
    }

    public void setPaths(int instance, String name, FileLoaderPriorityQueue priorityQueue, File store, File temp, String finalName) {
        this.storePath = store;
        this.tempPath = temp;
        this.currentAccount = instance;
        this.fileName = name;
        this.storeFileName = finalName;
        this.priorityQueue = priorityQueue;
    }

    public FileLoaderPriorityQueue getQueue() {
        return priorityQueue;
    }

    public boolean wasStarted() {
        return started && !paused;
    }

    public int getCurrentType() {
        return currentType;
    }

    private void removePart(ArrayList<Range> ranges, long start, long end) {
        if (ranges == null) return;
        if (totalBytesCount > 0) end = Math.min(end, totalBytesCount);
        if (end <= start) return;
        int i = 0;
        while (i < ranges.size() && ranges.get(i).end < start) i++;
        while (i < ranges.size() && ranges.get(i).start <= end) {
            Range previous = ranges.remove(i);
            start = Math.min(start, previous.start);
            end = Math.max(end, previous.end);
        }
        ranges.add(i, new Range(start, end));
    }

    long totalTime;

    private void addPart(ArrayList<Range> ranges, long start, long end, boolean save) {
        if (ranges == null || end <= start) return;
        boolean modified = false;
        for (int i = 0; i < ranges.size(); ) {
            Range range = ranges.get(i);
            if (range.start >= end) break;
            if (range.end <= start) {
                i++;
                continue;
            }
            modified = true;
            if (range.start < start) {
                ranges.set(i++, new Range(range.start, start));
                if (range.end > end) ranges.add(i, new Range(end, range.end));
            } else if (range.end > end) {
                ranges.set(i, new Range(end, range.end));
            } else {
                ranges.remove(i);
            }
            if (range.end >= end) break;
        }
        if (save) {
            if (modified) {
                ArrayList<FileLoadOperation.Range> rangesFinal = new ArrayList<>(ranges);
                if (fileWriteRunnable != null) {
                    filesQueue.cancelRunnable(fileWriteRunnable);
                    fileWriteRunnable.cancelPending();
                }
                final RandomAccessFile partsStream;
                synchronized (FileLoadOperation.this) {
                    partsStream = filePartsStream;
                }
                fileWriteRunnable = new LocalFileTask(() -> {
                    long time = System.currentTimeMillis();
                    try {
                        if (partsStream == null) {
                            return;
                        }
                        int countFinal = rangesFinal.size();
                        int payloadSize = 4 + 16 * countFinal;
                        int bufferSize = payloadSize + 8;
                        if (filesQueueByteBuffer == null) {
                            filesQueueByteBuffer = new ImmutableByteArrayOutputStream(bufferSize);
                        } else {
                            filesQueueByteBuffer.reset();
                        }
                        filesQueueByteBuffer.writeInt(countFinal);
                        for (int a = 0; a < countFinal; a++) {
                            Range rangeFinal = rangesFinal.get(a);
                            filesQueueByteBuffer.writeLong(rangeFinal.start);
                            filesQueueByteBuffer.writeLong(rangeFinal.end);
                        }
                        filesQueueByteBuffer.writeInt(PARTS_TRAILER);
                        filesQueueByteBuffer.writeInt(partsChecksum(filesQueueByteBuffer.buf, payloadSize, totalBytesCount));
                        synchronized (FileLoadOperation.this) {
                            if (!partsStream.getChannel().isOpen()) {
                                return;
                            }
                            partsStream.seek(0);
                            partsStream.write(filesQueueByteBuffer.buf, 0, bufferSize);
                            if (partsStream.length() > bufferSize) partsStream.setLength(bufferSize);
                        }
                    } catch (Exception e) {
                        FileLog.e(e, false);
                        if (AndroidUtilities.isENOSPC(e)) {
                            LaunchActivity.checkFreeDiscSpaceStatic(1);
                        } else if (AndroidUtilities.isEROFS(e)) {
                            SharedConfig.checkSdCard(cacheFileFinal);
                        }
                    }
                    totalTime += System.currentTimeMillis() - time;
                });
                if (!postLocalFileTask(fileWriteRunnable, false, 0)) {
                    onFail(false, 0);
                    return;
                }
                notifyStreamListeners();
            } else {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.e(cacheFileFinal + " downloaded duplicate file part " + start + " - " + end);
                }
            }
        }
    }

    private void notifyStreamListeners() {
        final ArrayList<FileLoadOperationStream> listeners;
        synchronized (this) {
            listeners = streamListeners == null ? null : new ArrayList<>(streamListeners);
        }
        if (listeners != null) {
            for (FileLoadOperationStream listener : listeners) listener.newDataAvailable();
        }
    }

    protected File getCacheFileFinal() {
        return cacheFileFinal;
    }

    protected File getCurrentFile() {
        final CountDownLatch countDownLatch = new CountDownLatch(1);
        final File[] result = new File[1];
        if (!postLocalFileTask(new LocalFileTask(() -> {
            result[0] = getCurrentFileFast();
            countDownLatch.countDown();
        }), true, 0)) return null;
        try {
            countDownLatch.await();
        } catch (Exception e) {
            FileLog.e(e);
        }
        return result[0];
    }

    protected File getCurrentFileFast() {
        if (state == stateFinished && !preloadFinished && (localFilePublished || cacheFileFinalReady)) {
            return cacheFileFinal;
        } else {
            return cacheFileTemp;
        }
    }

    private long getDownloadedLengthFromOffsetInternal(ArrayList<Range> ranges, final long offset, final long length) {
        if (ranges == null || state == stateFinished || ranges.isEmpty()) {
            if (state == stateFinished) {
                return length;
            }
            if (downloadedBytes == 0) {
                return 0;
            } else {
                return Math.min(length, Math.max(downloadedBytes - offset, 0));
            }
        } else {
            int count = ranges.size();
            Range range;
            Range minRange = null;
            long availableLength = length;
            for (int a = 0; a < count; a++) {
                range = ranges.get(a);
                if (offset <= range.start && (minRange == null || range.start < minRange.start)) {
                    minRange = range;
                }
                if (range.start <= offset && range.end > offset) {
                    availableLength = 0;
                    break;
                }
            }
            if (availableLength == 0) {
                return 0;
            } else if (minRange != null) {
                return Math.min(length, minRange.start - offset);
            } else {
                return Math.min(length, Math.max(totalBytesCount - offset, 0));
            }
        }
    }

    protected float getDownloadedLengthFromOffset(final float progress) {
        ArrayList<Range> ranges = notLoadedBytesRangesCopy;
        if (totalBytesCount == 0 || ranges == null) {
            return 0;
        }
        long offset = (long) (totalBytesCount * (double) progress);
        long available = getDownloadedLengthFromOffsetInternal(ranges, offset, totalBytesCount - offset);
        return Math.min(1f, progress + available / (float) totalBytesCount);
    }

    protected long[] getDownloadedLengthFromOffset(final long offset, final long length) {
        final CountDownLatch countDownLatch = new CountDownLatch(1);
        final long[] result = new long[3];
        if (!postLocalFileTask(new LocalFileTask(() -> {
            try {
                result[0] = getDownloadedLengthFromOffsetInternal(notLoadedBytesRanges, offset, length);
            } catch (Throwable e) {
                FileLog.e(e);
                result[0] = 0;
            }
            if (state == stateFinished && !preloadFinished && localFilePublished) {
                result[1] = 1;
            }
            if (state == stateFailed || state == stateCanceled) {
                result[2] = 1;
            }
            countDownLatch.countDown();
        }), true, 0)) return new long[] {0, 0, 1};
        try {
            countDownLatch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new long[] {0, 0, 1};

        }
        return result;
    }

    public String getFileName() {
        return fileName;
    }

    public long getDocumentId() {
        return documentId;
    }

    protected void removeStreamListener(final FileLoadOperationStream operation) {
        removeStreamListener(operation, null);
    }

    void removeStreamListener(final FileLoadOperationStream operation, FileLoader.StreamRegistration registration) {
        Runnable remove = () -> {
            FileLog.e("FileLoadOperation " + getFileName() + " removing stream listener " + operation);
            synchronized (this) {
                if (stream == operation && streamRegistration == registration) {
                    stream = null;
                    streamRegistration = null;
                }
                if (streamListenerRegistrations.get(operation) != registration) return;
                if (streamListeners != null) streamListeners.remove(operation);
                streamListenerRegistrations.remove(operation);
                releaseLocalFilesIfIdle();
            }
        };
        if (!postLocalFileTask(new LocalFileTask(remove), true, 0)) remove.run();
    }

    private final Runnable cancelAfterNoStreamListeners = () -> {
        pause();
        FileLoader.getInstance(currentAccount).cancelLoadFile(getFileName());
    };

    private void copyNotLoadedRanges() {
        if (notLoadedBytesRanges == null) {
            return;
        }
        notLoadedBytesRangesCopy = new ArrayList<>(notLoadedBytesRanges);
    }

    public void pause() {
        if (state != stateDownloading) {
            return;
        }
        paused = true;
        speedStartTime = 0;
        Utilities.stageQueue.postRunnable(() -> {
            if (isStory) {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("debug_loading: " + cacheFileFinal.getName() + " pause operation, clear requests");
                }
                clearOperation(null, false, true);
            } else {
                for (int i = 0; i < requestInfos.size(); i++) {
                    ConnectionsManager.getInstance(currentAccount).failNotRunningRequest(requestInfos.get(i).requestToken);
                }
            }
        });
    }

    public boolean start() {
        final FileLoadOperationStream reader;
        final FileLoader.StreamRegistration registration;
        final long offset;
        final boolean priority;
        synchronized (this) {
            reader = stream;
            registration = streamRegistration;
            offset = streamOffset;
            priority = streamPriority;
        }
        return startWithRegistration(reader, offset, priority, registration);
    }

    private int requestLimit(int chunkSize, int preset) {
        if (chunkSize <= 0) return preset;
        if (lowBandwidth) {
            return Math.max(1, Math.min(LOW_BANDWIDTH_REQUESTS,
                    LOW_BANDWIDTH_CHUNK * LOW_BANDWIDTH_REQUESTS / chunkSize));
        }
        return useDownloadByteBudget && !wsBypassDownloadProfile ? downloadByteBudget / chunkSize : preset;
    }

    private void updateDownloadByteBudget() {
        useDownloadByteBudget = !MessagesController.getInstance(currentAccount).config.downloadImprovementKillswitch.get() &&
                totalBytesCount > 0 && key == null && !encryptFile && !isPreloadVideoOperation && preloadPrefixSize == 0;
        if (useDownloadByteBudget) {
            boolean premium = UserConfig.getInstance(currentAccount).isPremium();
            downloadConnectionsCount = premium ? ConnectionsManager.DownloadConnectionsCount : 2;
            downloadByteBudget = (premium ? 16 : 2) * 1024 * 1024;
        }
        currentMaxDownloadRequests = requestLimit(currentDownloadChunkSize, currentMaxDownloadRequests);
    }

    private boolean canUseDownloadByteBudget() {
        return currentDownloadChunkSize != 0 && !forceSmallChunk && !isStory && !isStream;
    }

    public boolean start(final FileLoadOperationStream stream, final long streamOffset, final boolean streamPriority) {
        final FileLoader.StreamRegistration registration;
        synchronized (this) {
            registration = this.stream == stream ? streamRegistration : null;
        }
        return startWithRegistration(stream, streamOffset, streamPriority, registration);
    }

    protected boolean startWithRegistration(final FileLoadOperationStream stream, final long streamOffset, final boolean streamPriority, FileLoader.StreamRegistration registration) {
        synchronized (this) {
            localFileTasks++;
        }
        try {
            return startLocalFiles(stream, streamOffset, streamPriority, registration);
        } catch (RuntimeException e) {
            if (state != stateFailed && state != stateCanceled) onFail(false, 0);
            throw e;
        } finally {
            synchronized (this) {
                localFileTasks--;
                releaseLocalFilesIfIdle();
            }
        }
    }

    private boolean startLocalFiles(final FileLoadOperationStream stream, final long streamOffset, final boolean streamPriority, FileLoader.StreamRegistration registration) {
        synchronized (localFileIoLock) {
            return startLocalFilesLocked(stream, streamOffset, streamPriority, registration);
        }
    }

    private static final int PARTS_TRAILER = 0x4e475201;
    private static final int MIN_PART_SIZE = 32 * 1024;

    private static int partsChecksum(byte[] data, int length, long fileSize) {
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(data, 0, length);
        for (int shift = 0; shift < 64; shift += 8) crc.update((int) (fileSize >>> shift));
        return (int) crc.getValue();
    }

    private boolean restoreMissingRanges(long dataLength) throws java.io.IOException {
        if (dataLength <= 0 || dataLength > totalBytesCount) return false;
        long length = filePartsStream.length();
        if (length < 20 || length > 12 + 16L * (FileLoader.DEFAULT_MAX_FILE_SIZE_PREMIUM / MIN_PART_SIZE)) return false;
        int slots = (int) ((length - 4) / 16);
        int payloadSize = 4 + slots * 16;
        if (length != payloadSize && length != payloadSize + 8) return false;
        byte[] raw = new byte[(int) length];
        filePartsStream.readFully(raw);
        java.nio.ByteBuffer data = java.nio.ByteBuffer.wrap(raw);
        int count = data.getInt();
        if (count < 1 || count > slots) return false;
        if (length != payloadSize && (count != slots || data.getInt(payloadSize) != PARTS_TRAILER
                || data.getInt(payloadSize + 4) != partsChecksum(raw, payloadSize, totalBytesCount))) return false;

        ArrayList<Range> missing = new ArrayList<>(slots);
        for (int i = 0; i < slots; i++) {
            long start = data.getLong();
            long end = data.getLong();
            if (start < 0 || start >= end || end > totalBytesCount || start % MIN_PART_SIZE != 0
                    || end != totalBytesCount && end % MIN_PART_SIZE != 0) return false;
            missing.add(new Range(start, end));
        }
        Collections.sort(missing, (a, b) -> Long.compare(a.start, b.start));
        int kept = 0;
        for (int i = 0; i < slots; i++) {
            Range range = missing.get(i);
            if (kept > 0) {
                Range previous = missing.get(kept - 1);
                if (range.start < previous.end && count == slots) return false;
                if (range.start <= previous.end) {
                    missing.set(kept - 1, new Range(previous.start, Math.max(previous.end, range.end)));
                    continue;
                }
            }
            if (range.start > dataLength) return false;
            missing.set(kept++, range);
        }
        if (dataLength < totalBytesCount && missing.get(kept - 1).end != totalBytesCount) return false;
        notLoadedBytesRanges.addAll(missing.subList(0, kept));
        notRequestedBytesRanges.addAll(notLoadedBytesRanges);
        return true;
    }

    private boolean startLocalFilesLocked(final FileLoadOperationStream stream, final long streamOffset, final boolean streamPriority, FileLoader.StreamRegistration registration) {
        startTime = System.currentTimeMillis();
        updateParams();
        if (currentDownloadChunkSize == 0) {
            if (forceSmallChunk) {
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("debug_loading: restart with small chunk");
                }
                currentDownloadChunkSize =  1024 * 32;
                currentMaxDownloadRequests = 4;
            } else if (isStory) {
                currentDownloadChunkSize = downloadChunkSizeBig;
                currentMaxDownloadRequests = maxDownloadRequestsBig;
            } else if (isStream) {
                currentDownloadChunkSize = downloadChunkSizeAnimation;
                currentMaxDownloadRequests = maxDownloadRequestsAnimation;
            } else {
                boolean bigChunk = totalBytesCount >= bigFileSizeFrom;
                currentDownloadChunkSize = bigChunk ? downloadChunkSizeBig : downloadChunkSize;
                currentMaxDownloadRequests = bigChunk ? maxDownloadRequestsBig : maxDownloadRequests;
                updateDownloadByteBudget();
            }
        }
        final boolean alreadyStarted = state != stateIdle;
        final boolean wasPaused = paused;
        paused = false;
        if (stream != null) {
            if (!postLocalFileTask(new LocalFileTask(() -> {
                if (registration != null && !registration.isAttachedTo(this)) return;
                if (alreadyStarted && state == stateCancelling) {
                    state = stateDownloading;
                }
                if (streamPriority) {
                    long offset = alignStreamOffset(streamOffset / (long) currentDownloadChunkSize * (long) currentDownloadChunkSize);
                    if (priorityRequestInfo != null && priorityRequestInfo.offset != offset) {
                        final int requestToken = priorityRequestInfo.requestToken;
                        requestInfos.remove(priorityRequestInfo);
                        AndroidUtilities.runOnUIThread(() -> uiRequestTokens.remove((Integer) requestToken));
                        requestedBytesCount -= priorityRequestInfo.chunkSize;
                        removePart(notRequestedBytesRanges, priorityRequestInfo.offset, priorityRequestInfo.offset + priorityRequestInfo.chunkSize);
                        if (priorityRequestInfo.requestToken != 0) {
                            ConnectionsManager.getInstance(currentAccount).cancelRequest(priorityRequestInfo.requestToken, true);
                            requestsCount--;
                        }
                        if (BuildVars.DEBUG_VERSION) {
                            FileLog.d("frame get cancel request at offset " + priorityRequestInfo.offset);
                        }
                        priorityRequestInfo = null;
                    }
                    if (priorityRequestInfo == null) {
                        streamPriorityStartOffset = offset;
                    }
                } else {
                    streamStartOffset = streamOffset / currentDownloadChunkSize * currentDownloadChunkSize;
                }
                if (addStreamListener(stream, registration)) {
                    FileLog.e("FileLoadOperation " + getFileName() + " start, adding stream " + stream);
                }
                if (registration != null && !registration.isAttachedTo(this)) return;
                if (streamListeners != null && !streamListeners.isEmpty()) {
                    Utilities.stageQueue.cancelRunnable(cancelAfterNoStreamListeners);
                }
                if (alreadyStarted) {
                    if (preloadedBytesRanges != null && getDownloadedLengthFromOffsetInternal(notLoadedBytesRanges, streamStartOffset, 1) == 0) {
                        if (preloadedBytesRanges.get(streamStartOffset) != null) {
                            nextPartWasPreloaded = true;
                        }
                    }
                    startDownloadRequest(-1);
                    nextPartWasPreloaded = false;
                }
                if (notLoadedBytesRanges != null) {
                    notifyStreamListeners();
                }
            }), true, 0)) {
                onFail(false, 0);
                return false;
            }
        } else if (alreadyStarted) {
            if (!postLocalFileTask(new LocalFileTask(() -> {
                if (state == stateCancelling) {
                    state = stateDownloading;
                }
                startDownloadRequest(-1);
            }), true, 0)) {
                onFail(false, 0);
                return false;
            }
        }
        if (alreadyStarted) {
            return wasPaused;
        }
        beginLocalFileUse();
        if (location == null && webLocation == null) {
            if (BuildVars.DEBUG_VERSION) {
                FileLog.d("loadOperation: no location, failing");
            }
            onFail(true, 0);
            return false;
        }

        streamStartOffset = streamOffset / currentDownloadChunkSize * currentDownloadChunkSize;
        isCdn = false;

        if (allowDisordererFileSave && totalBytesCount > 0 && totalBytesCount > currentDownloadChunkSize) {
            notLoadedBytesRanges = new ArrayList<>();
            notRequestedBytesRanges = new ArrayList<>();
        }

        String fileNameFinal;
        String fileNameTemp;
        String fileNameParts = null;
        String fileNamePreload = null;
        String fileNameIv = null;
        if (webLocation != null) {
            String md5 = Utilities.MD5(webFile.url);
            if (encryptFile) {
                fileNameTemp = md5 + ".temp.enc";
                fileNameFinal = md5 + "." + ext + ".enc";
                if (key != null) {
                    fileNameIv = md5 + "_64.iv.enc";
                }
            } else {
                fileNameTemp = md5 + ".temp";
                fileNameFinal = md5 + "." + ext;
                if (key != null) {
                    fileNameIv = md5 + "_64.iv";
                }
            }
        } else {
            if (location.volume_id != 0 && location.local_id != 0) {
                if (datacenterId == Integer.MIN_VALUE || location.volume_id == Integer.MIN_VALUE || datacenterId == 0) {
                    onFail(true, 0);
                    return false;
                }

                if (encryptFile) {
                    fileNameTemp = location.volume_id + "_" + location.local_id + ".temp.enc";
                    fileNameFinal = location.volume_id + "_" + location.local_id + "." + ext + ".enc";
                    if (key != null) {
                        fileNameIv = location.volume_id + "_" + location.local_id + "_64.iv.enc";
                    }
                } else {
                    fileNameTemp = location.volume_id + "_" + location.local_id + ".temp";
                    fileNameFinal = location.volume_id + "_" + location.local_id + "." + ext;
                    if (key != null) {
                        fileNameIv = location.volume_id + "_" + location.local_id + "_64.iv";
                    }
                    if (notLoadedBytesRanges != null) {
                        fileNameParts = location.volume_id + "_" + location.local_id + "_64.pt";
                    }
                    fileNamePreload = location.volume_id + "_" + location.local_id + "_64.preload";
                }
            } else {
                if (datacenterId == 0 || location.id == 0) {
                    onFail(true, 0);
                    return false;
                }
                if (encryptFile) {
                    fileNameTemp = datacenterId + "_" + location.id + ".temp.enc";
                    fileNameFinal = datacenterId + "_" + location.id + ext + ".enc";
                    if (key != null) {
                        fileNameIv = datacenterId + "_" + location.id + "_64.iv.enc";
                    }
                } else {
                    fileNameTemp = datacenterId + "_" + location.id + ".temp";
                    fileNameFinal = datacenterId + "_" + location.id + ext;
                    if (key != null) {
                        fileNameIv = datacenterId + "_" + location.id + "_64.iv";
                    }
                    if (notLoadedBytesRanges != null) {
                        fileNameParts = datacenterId + "_" + location.id + "_64.pt";
                    }
                    fileNamePreload = datacenterId + "_" + location.id + "_64.preload";
                }
            }
        }

        requestInfos = new ArrayList<>(currentMaxDownloadRequests);
        cancelledRequestInfos = new ArrayList<>();
        delayedRequestInfos = new ArrayList<>(currentMaxDownloadRequests - 1);
        state = stateDownloading;

        if (parentObject instanceof TLRPC.TL_theme) {
            TLRPC.TL_theme theme = (TLRPC.TL_theme) parentObject;
            cacheFileFinal = new File(ApplicationLoader.getFilesDirFixed(), "remote" + theme.id + ".attheme");
        } else {
            if (!encryptFile) {
                cacheFileFinal = new File(storePath, storeFileName);
            } else {
                cacheFileFinal = new File(storePath, fileNameFinal);
            }
        }
        leaseLocalFile(cacheFileFinal);
        boolean finalFileExist = cacheFileFinalReady = !needsUniqueDocumentName && cacheFileFinal.exists();
        if (finalFileExist && (parentObject instanceof TLRPC.TL_theme || (totalBytesCount != 0 && !ungzip && totalBytesCount != cacheFileFinal.length()))) {
            FilePathDatabase.ExistingFileUse use = delegate.existingFileUse(cacheFileFinal.toString());
            if (use == FilePathDatabase.ExistingFileUse.MAPPED && pathSaveData == null) pathSaveData = existingPathData;
            if (use == FilePathDatabase.ExistingFileUse.UNKNOWN ||
                    (use == FilePathDatabase.ExistingFileUse.MAPPED && pathSaveData == null) ||
                    (use == FilePathDatabase.ExistingFileUse.UNMAPPED && !cacheFileFinal.delete() && cacheFileFinal.exists())) {
                cacheFileFinalReady = false;
                cacheFileFinal = null;
                onFail(true, 1);
                return false;
            }
            if (use == FilePathDatabase.ExistingFileUse.MAPPED) {
                needsUniqueDocumentName = true;
            }
            finalFileExist = use == FilePathDatabase.ExistingFileUse.LOCAL;
        }
        cacheFileFinalReady = finalFileExist;

        if (!finalFileExist) {
            cacheFileTemp = new File(tempPath, fileNameTemp);
            leaseLocalFile(cacheFileTemp);
            if (ungzip) {
                cacheFileGzipTemp = new File(tempPath, fileNameTemp + ".gz");
                leaseLocalFile(cacheFileGzipTemp);
            }
            boolean newKeyGenerated = false;

            if (encryptFile) {
                File keyFile = new File(FileLoader.getInternalCacheDir(), fileNameFinal + ".key");
                leaseLocalFile(keyFile);
                try (RandomAccessFile file = new RandomAccessFile(keyFile, "rws")) {
                    long len = keyFile.length();
                    encryptKey = new byte[32];
                    encryptIv = new byte[16];
                    if (len > 0 && len % 48 == 0) {
                        file.read(encryptKey, 0, 32);
                        file.read(encryptIv, 0, 16);
                    } else {
                        Utilities.random.nextBytes(encryptKey);
                        Utilities.random.nextBytes(encryptIv);
                        file.write(encryptKey);
                        file.write(encryptIv);
                        newKeyGenerated = true;
                    }
                } catch (Exception e) {
                    if (AndroidUtilities.isENOSPC(e)) {
                        LaunchActivity.checkFreeDiscSpaceStatic(1);
                        FileLog.e(e, false);
                    } else if (AndroidUtilities.isEROFS(e)) {
                        SharedConfig.checkSdCard(cacheFileFinal);
                        FileLog.e(e, false);
                    } else {
                        FileLog.e(e);
                    }
                }
            }

            boolean[] preloaded = new boolean[]{false};
            if (supportsPreloading && fileNamePreload != null) {
                cacheFilePreload = new File(tempPath, fileNamePreload);
                leaseLocalFile(cacheFilePreload);
                boolean closeStream = false;
                try {
                    preloadStream = new RandomAccessFile(cacheFilePreload, "rws");
                    long len = preloadStream.length();
                    long readOffset = 0;
                    preloadStreamFileOffset = 1;
                    if (len - readOffset > 1) {
                        preloaded[0] = preloadStream.readByte() != 0;
                        readOffset += 1;
                        while (readOffset < len) {
                            if (len - readOffset < 8) {
                                break;
                            }
                            long offset = preloadStream.readLong();
                            readOffset += 8;
                            if (len - readOffset < 8 || offset < 0 || offset > totalBytesCount) {
                                break;
                            }
                            long size = preloadStream.readLong();
                            readOffset += 8;
                            if (len - readOffset < size || size > currentDownloadChunkSize) {
                                break;
                            }
                            PreloadRange range = new PreloadRange(readOffset, size);
                            readOffset += size;
                            preloadStream.seek(readOffset);
                            if (len - readOffset < 24) {
                                break;
                            }
                            foundMoovSize = preloadStream.readLong();
                            if (foundMoovSize != 0) {
                                moovFound = nextPreloadDownloadOffset > totalBytesCount / 2 ? 2 : 1;
                                preloadNotRequestedBytesCount = foundMoovSize;
                            }
                            nextPreloadDownloadOffset = preloadStream.readLong();
                            nextAtomOffset = preloadStream.readLong();
                            readOffset += 24;

                            if (preloadedBytesRanges == null) {
                                preloadedBytesRanges = new HashMap<>();
                            }
                            if (requestedPreloadedBytesRanges == null) {
                                requestedPreloadedBytesRanges = new HashMap<>();
                            }
                            preloadedBytesRanges.put(offset, range);
                            requestedPreloadedBytesRanges.put(offset, 1);

                            totalPreloadedBytes += size;
                            preloadStreamFileOffset += 36 + size;
                        }
                    }
                    preloadStream.seek(preloadStreamFileOffset);
                } catch (Exception e) {
                    FileLog.e(e, false);
                }
                if (!isPreloadVideoOperation && preloadedBytesRanges == null) {
                    cacheFilePreload = null;
                    try {
                        if (preloadStream != null) {
                            try {
                                preloadStream.getChannel().close();
                            } catch (Exception e) {
                                FileLog.e(e);
                            }
                            preloadStream.close();
                            preloadStream = null;
                        }
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
            }

            if (fileNameParts != null) {
                cacheFileParts = new File(tempPath, fileNameParts);
                leaseLocalFile(cacheFileParts);
                if (!cacheFileTemp.exists()) {
                    cacheFileParts.delete();
                }
                try {
                    filePartsStream = new RandomAccessFile(cacheFileParts, "rws");
                    if (!restoreMissingRanges(cacheFileTemp.length())) {
                        filePartsStream.setLength(0);
                    }
                } catch (Exception e) {
                    FileLog.e(e, !AndroidUtilities.isFilNotFoundException(e));
                }
            }

            if (fileMetadata != null) {
                FileLoader.getInstance(currentAccount).getFileDatabase().saveFileDialogId(cacheFileParts, fileMetadata);
                FileLoader.getInstance(currentAccount).getFileDatabase().saveFileDialogId(cacheFileTemp, fileMetadata);
            }


            if (cacheFileTemp.exists()) {
                if (newKeyGenerated) {
                    cacheFileTemp.delete();
                } else {
                    long totalDownloadedLen = cacheFileTemp.length();
                    if (fileNameParts != null && notLoadedBytesRanges.isEmpty()) {
                        requestedBytesCount = downloadedBytes = 0;
                    } else if (fileNameIv != null && (totalDownloadedLen % currentDownloadChunkSize) != 0) {
                        requestedBytesCount = 0;
                    } else {
                        requestedBytesCount = downloadedBytes = floorDiv(cacheFileTemp.length(), currentDownloadChunkSize) * currentDownloadChunkSize;
                    }
                    if (notLoadedBytesRanges != null && notLoadedBytesRanges.isEmpty()) {
                        notLoadedBytesRanges.add(new Range(downloadedBytes, totalBytesCount));
                        notRequestedBytesRanges.add(new Range(downloadedBytes, totalBytesCount));
                    }
                }
            } else if (notLoadedBytesRanges != null && notLoadedBytesRanges.isEmpty()) {
                notLoadedBytesRanges.add(new Range(0, totalBytesCount));
                notRequestedBytesRanges.add(new Range(0, totalBytesCount));
            }
            if (notLoadedBytesRanges != null) {
                downloadedBytes = totalBytesCount;
                int size = notLoadedBytesRanges.size();
                Range range;
                for (int a = 0; a < size; a++) {
                    range = notLoadedBytesRanges.get(a);
                    downloadedBytes -= (range.end - range.start);
                }
                requestedBytesCount = downloadedBytes;
            }

            if (BuildVars.LOGS_ENABLED) {
                if (isPreloadVideoOperation) {
                    FileLog.d("start preloading file to temp = " + cacheFileTemp);
                } else {
                    FileLog.d("start loading file to temp = " + cacheFileTemp + " final = " + cacheFileFinal + " priority" + priority);
                }
            }

            if (fileNameIv != null) {
                cacheIvTemp = new File(tempPath, fileNameIv);
                leaseLocalFile(cacheIvTemp);
                try {
                    fiv = new RandomAccessFile(cacheIvTemp, "rws");
                    if (downloadedBytes != 0 && !newKeyGenerated) {
                        long len = cacheIvTemp.length();
                        if (len > 0 && len % 64 == 0) {
                            fiv.read(iv, 0, 64);
                        } else {
                            requestedBytesCount = downloadedBytes = 0;
                        }
                    }
                } catch (Exception e) {
                    requestedBytesCount = downloadedBytes = 0;
                    if (AndroidUtilities.isENOSPC(e)) {
                        LaunchActivity.checkFreeDiscSpaceStatic(1);
                        FileLog.e(e, false);
                    } else if (AndroidUtilities.isEROFS(e)) {
                        SharedConfig.checkSdCard(cacheFileFinal);
                        FileLog.e(e, false);
                    } else {
                        FileLog.e(e);
                    }
                }
            }
            if (!isPreloadVideoOperation && downloadedBytes != 0 && totalBytesCount > 0) {
                copyNotLoadedRanges();
            }
            updateProgress();
            try {
                fileOutputStream = new RandomAccessFile(cacheFileTemp, "rws");
                if (fileNameParts != null && fileOutputStream.length() > totalBytesCount) {
                    fileOutputStream.setLength(0);
                }
                if (downloadedBytes != 0) {
                    fileOutputStream.seek(downloadedBytes);
                }
            } catch (Exception e) {
                FileLog.e(e, false);
                if (AndroidUtilities.isENOSPC(e)) {
                    LaunchActivity.checkFreeDiscSpaceStatic(1);
                    onFail(true, -1);
                    return false;
                } else if (AndroidUtilities.isEROFS(e)) {
                    SharedConfig.checkSdCard(cacheFileFinal);
                    FileLog.e(e, false);
                    onFail(true, -1);
                    return false;
                } else if (fileNameParts != null) {
                    onFail(true, 0);
                    return false;
                }
            }
            if (fileOutputStream == null) {
                onFail(true, 0);
                return false;
            }
            started = true;
            LocalFileTask startTask = new LocalFileTask(() -> {
                if (state != stateDownloading) return;
                boolean videoPreloaded = isPreloadVideoOperation && preloaded[0];
                boolean preloadedByPrefixSize = preloadPrefixSize > 0 && downloadedBytes >= preloadPrefixSize && canFinishPreload();
                if (totalBytesCount != 0 && (videoPreloaded || downloadedBytes == totalBytesCount || preloadedByPrefixSize)) {
                    try {
                        onFinishLoadingFile(false, FINISH_CODE_FILE_ALREADY_EXIST, videoPreloaded || preloadedByPrefixSize);
                    } catch (Exception e) {
                        onFail(true, 0);
                    }
                } else {
                    startDownloadRequest(-1);
                }
            });
            if (!postLocalFileTask(startTask, true, 0)) {
                onFail(false, 0);
                return false;
            }
        } else {
            started = true;
            try {
                onFinishLoadingFile(false, FINISH_CODE_FILE_ALREADY_EXIST, false);
                if (pathSaveData != null) {
                    delegate.saveFilePath(pathSaveData, cacheFileFinal);
                }
            } catch (Exception e) {
                FileLog.e(e, false);
                if (AndroidUtilities.isENOSPC(e)) {
                    LaunchActivity.checkFreeDiscSpaceStatic(1);
                    onFail(true, -1);
                } if (AndroidUtilities.isEROFS(e)) {
                    SharedConfig.checkSdCard(cacheFileFinal);
                    onFail(true, -1);
                    return false;
                } else {
                    onFail(true, 0);
                }
            }
        }
        return true;
    }

    public void updateProgress() {
        if (delegate != null && downloadedBytes != totalBytesCount && totalBytesCount > 0) {
            delegate.didChangedLoadProgress(FileLoadOperation.this, downloadedBytes, totalBytesCount);
        }
    }

    public boolean isPaused() {
        return paused;
    }

    public void setIsPreloadVideoOperation(boolean value) {
        synchronized (localFileIoLock) {
            setPreloadMode(value);
        }
    }

    private void setPreloadMode(boolean value) {
        if (isPreloadVideoOperation == value || value && totalBytesCount <= preloadMaxBytes) {
            return;
        }
        FileLog.e("setIsPreloadVideoOperation " + value + " file=" + fileName);
        if (!value && isPreloadVideoOperation) {
            if (state == stateFinished) {
                isPreloadVideoOperation = value;
                if (canUseDownloadByteBudget()) {
                    updateDownloadByteBudget();
                }
                state = stateIdle;
                preloadFinished = false;
                start();
            } else if (state == stateDownloading) {
                Utilities.stageQueue.postRunnable(() -> {
                    requestedBytesCount = 0;
                    clearOperation(null, true, true);
                    isPreloadVideoOperation = value;
                    if (canUseDownloadByteBudget()) {
                        updateDownloadByteBudget();
                    }
                    startDownloadRequest(-1);
                });
            } else {
                isPreloadVideoOperation = value;
            }
        } else {
            isPreloadVideoOperation = value;
        }
    }

    public boolean isPreloadVideoOperation() {
        return isPreloadVideoOperation;
    }

    public boolean isPreloadFinished() {
        return preloadFinished;
    }

    public void cancel() {
        cancel(false);
    }

    private void cancel(boolean deleteFiles) {
        retireCdnAuxRequests(getLocalFileGeneration());
        LocalFileTask cancel = new LocalFileTask(() -> cancelOnStage(deleteFiles));
        if (!postLocalFileTask(cancel, true, 0)) {
            new LocalFileTask(() -> cancelOnStage(deleteFiles)).run();
        }
    }

    private void cancelOnStage(boolean deleteFiles) {
        retireCdnAuxRequests(getLocalFileGeneration());
        if ((state != stateFinished && state != stateFailed && state != stateCanceled && state != stateCancelling)
                || (state == stateFinished && localFileRetryPending)) {
            state = stateCancelling;
            Utilities.stageQueue.cancelRunnable(pacedDownloadRequest);
            cancelRequests(null);
            onFail(false, 1);
        }
        if (deleteFiles) {
            if (cacheFileFinal != null && (!needsUniqueDocumentName || localFilePublished)) {
                try {
                    if (!cacheFileFinal.delete()) {
                        cacheFileFinal.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (cacheFileTemp != null) {
                try {
                    if (!cacheFileTemp.delete()) {
                        cacheFileTemp.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (cacheFileParts != null) {
                try {
                    if (!cacheFileParts.delete()) {
                        cacheFileParts.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (cacheIvTemp != null) {
                try {
                    if (!cacheIvTemp.delete()) {
                        cacheIvTemp.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (cacheFilePreload != null) {
                try {
                    if (!cacheFilePreload.delete()) {
                        cacheFilePreload.deleteOnExit();
                    }
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    private void cancelRequests(Runnable fullyCancelled) {
        FileLog.d("cancelRequests" + (fullyCancelled != null ? " with callback" : ""));
        int[] waitingForCancelledCount = new int[] {1};
        if (requestInfos != null) {
            for (int a = 0; a < requestInfos.size(); a++) {
                RequestInfo requestInfo = requestInfos.get(a);
                if (requestInfo.requestToken != 0 && !requestInfo.cancelled) {
                    requestInfo.cancelling = true;
                    if (fullyCancelled == null) {
                        requestInfo.cancelled = true;
                        FileLog.d("cancelRequests cancel " + requestInfo.requestToken);
                        ConnectionsManager.getInstance(currentAccount).cancelRequest(requestInfo.requestToken, true);
                    } else {
                        requestInfo.whenCancelled = () -> {
                            requestInfo.whenCancelled = null;
                            requestInfo.cancelled = true;
                            waitingForCancelledCount[0]--;
                            if (waitingForCancelledCount[0] == 0) {
                                fullyCancelled.run();
                            }
                        };
                        waitingForCancelledCount[0]++;
                        FileLog.d("cancelRequests cancel " + requestInfo.requestToken + " with callback");
                        ConnectionsManager.getInstance(currentAccount).cancelRequest(requestInfo.requestToken, true, () -> {
                            if (requestInfo.whenCancelled != null) {
                                requestInfo.whenCancelled.run();
                            }
                        });
                    }
                }
            }
        }
        if (--waitingForCancelledCount[0] == 0 && fullyCancelled != null) {
            fullyCancelled.run();
        }
    }

    private void cleanup() {
        synchronized (localFileIoLock) {
            cleanupLocalFiles();
        }
    }

    private void cleanupLocalFiles() {
        try {
            if (fileOutputStream != null) {
                try {
                    fileOutputStream.getChannel().close();
                } catch (Exception e) {
                    FileLog.e(e);
                }
                fileOutputStream.close();
                fileOutputStream = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        try {
            if (preloadStream != null) {
                try {
                    preloadStream.getChannel().close();
                } catch (Exception e) {
                    FileLog.e(e);
                }
                preloadStream.close();
                preloadStream = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        final RandomAccessFile partsStream;
        synchronized (this) {
            partsStream = filePartsStream;
            filePartsStream = null;
        }
        if (partsStream != null) {
            LocalFileTask close = new LocalFileTask(() -> closePartsStream(partsStream));
            if (!postLocalFileTask(close, false, 0)) {
                if (fileWriteRunnable != null) {
                    filesQueue.cancelRunnable(fileWriteRunnable);
                    fileWriteRunnable.cancelPending();
                }
                closePartsStream(partsStream);
            }
        }

        try {
            if (fiv != null) {
                fiv.close();
                fiv = null;
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
        if (delayedRequestInfos != null) {
            for (int a = 0; a < delayedRequestInfos.size(); a++) {
                RequestInfo requestInfo = delayedRequestInfos.get(a);
                if (requestInfo.response != null) {
                    requestInfo.response.disableFree = false;
                    requestInfo.response.freeResources();
                } else if (requestInfo.responseWeb != null) {
                    requestInfo.responseWeb.disableFree = false;
                    requestInfo.responseWeb.freeResources();
                } else if (requestInfo.responseCdn != null) {
                    requestInfo.responseCdn.disableFree = false;
                    requestInfo.responseCdn.freeResources();
                }
            }
            delayedRequestInfos.clear();
        }
    }

    private void onFinishLoadingFile(final boolean increment, int finishCode, boolean preload) {
        if (state != stateDownloading && state != stateCancelling) {
            return;
        }
        if (!isPreloadVideoOperation && !preload && finishCode == FINISH_CODE_DEFAULT
                && notLoadedBytesRanges != null && !notLoadedBytesRanges.isEmpty()) {
            onFail(false, 0);
            return;
        }
        final long generation = getLocalFileGeneration();
        new LocalFileTask(() -> finishLoadingLocalFile(increment, finishCode, preload, generation)).run();
    }

    private void finishLoadingLocalFile(final boolean increment, int finishCode, boolean preload, long generation) {
        synchronized (localFileIoLock) {
            finishLoadingLocalFileLocked(increment, finishCode, preload, generation);
        }
    }

    private void finishLoadingLocalFileLocked(final boolean increment, int finishCode, boolean preload, long generation) {
        if (!isLocalFileUseCurrent(generation)) return;
        retireCdnAuxRequests(generation);
        localFileRetryPending = false;
        state = stateFinished;
        notifyStreamListeners();
        cleanup();
        if (isPreloadVideoOperation || preload) {
            preloadFinished = true;
            if (BuildVars.DEBUG_VERSION) {
                if (finishCode == FINISH_CODE_FILE_ALREADY_EXIST) {
                    FileLog.d("file already exist " + cacheFileTemp);
                } else {
                    FileLog.d("finished preloading file to " + cacheFileTemp + " loaded " + downloadedBytes + " of " + totalBytesCount + " prefSize=" + preloadPrefixSize);
                }
            }
            if (fileMetadata != null) {
                if (cacheFileTemp != null) {
                    FileLoader.getInstance(currentAccount).getFileDatabase().removeFiles(Collections.singletonList(new CacheModel.FileInfo(cacheFileTemp)));
                }
                if (cacheFileParts != null) {
                    FileLoader.getInstance(currentAccount).getFileDatabase().removeFiles(Collections.singletonList(new CacheModel.FileInfo(cacheFileParts)));
                }
            }
            try {
                delegate.didPreFinishLoading(FileLoadOperation.this, cacheFileFinal);
                delegate.didFinishLoadingFile(FileLoadOperation.this, cacheFileFinal);
            } finally {
                finishLocalFileUse(generation);
            }
        } else {
            final File cacheIvTempFinal = cacheIvTemp;
            final File cacheFilePartsFinal = cacheFileParts;
            final File cacheFilePreloadFinal = cacheFilePreload;
            final File cacheFileTempFinal = cacheFileTemp;
            LocalFileTask finalizeFile = new LocalFileTask(() -> {
                try {
                    finalizeLocalFile(increment, generation, cacheIvTempFinal, cacheFilePartsFinal,
                            cacheFilePreloadFinal, cacheFileTempFinal);
                } catch (Exception e) {
                    FileLog.e(e);
                    failLocalFileFinalization(generation);
                }
            });
            if (!postLocalFileTask(finalizeFile, false, 0)) {
                onFail(false, 0);
                return;
            }
            cacheIvTemp = null;
            cacheFileParts = null;
            cacheFilePreload = null;
            delegate.didPreFinishLoading(FileLoadOperation.this, cacheFileFinal);
        }

    }

    private void finalizeLocalFile(boolean increment, long generation, File ivFile, File partsFile,
                                  File preloadFile, File tempFile) {
        synchronized (localFileIoLock) {
            finalizeLocalFileLocked(increment, generation, ivFile, partsFile, preloadFile, tempFile);
        }
    }

    private void finalizeLocalFileLocked(boolean increment, long generation, File ivFile, File partsFile,
                                        File preloadFile, File tempFile) {
        if (!isLocalFileUseCurrent(generation) || state != stateFinished) return;
        if (ivFile != null) ivFile.delete();
        if (partsFile != null) partsFile.delete();
        if (preloadFile != null) preloadFile.delete();
        File source = tempFile;
        if (source != null) {
            if (ungzip) {
                try {
                    try (FileInputStream rawInput = new FileInputStream(source);
                         GZIPInputStream input = new GZIPInputStream(rawInput);
                         FileOutputStream output = new FileOutputStream(cacheFileGzipTemp)) {
                        byte[] buffer = new byte[4096];
                        int length, total = 0;
                        while ((length = input.read(buffer)) > 0) {
                            Thread.yield();
                            output.write(buffer, 0, length);
                            total += length;
                            if (total >= 1024 * 1024 * 2) break;
                        }
                        output.getFD().sync();
                    }
                    source.delete();
                    cacheFileTemp = source = cacheFileGzipTemp;
                    ungzip = false;
                } catch (ZipException zipException) {
                    ungzip = false;
                } catch (Exception e) {
                    FileLog.e(e, !AndroidUtilities.isFilNotFoundException(e));
                    failLocalFileFinalization(generation);
                    return;
                }
            }
            if (!source.isFile()) {
                if (canUseSharedCanonicalFile()) {
                    cacheFileFinalReady = true;
                    localFilePublished = true;
                    final File sharedFile = cacheFileFinal;
                    LocalFileTask finished = new LocalFileTask(() -> finishLocalFileOnStage(increment, generation, sharedFile));
                    if (!postLocalFileTask(finished, true, 0)) failLocalFileFinalization(generation);
                    return;
                }
                failLocalFileFinalization(generation);
                return;
            }
            final long finalLength = source.length();
            boolean renamed;
            File reservedDocumentFile = null;
            if (parentObject instanceof TLRPC.TL_theme) {
                renamed = copyLocalFileToFinal(source, finalLength);
            } else {
                try {
                    if (pathSaveData != null) {
                        synchronized (needsUniqueDocumentName ? localFileIoLock : lockObject) {
                            cacheFileFinal = new File(storePath, storeFileName);
                            int count = 1;
                            while (needsUniqueDocumentName ? !FileLoader.reserveDocumentFile(cacheFileFinal) : cacheFileFinal.exists()) {
                                int lastDotIndex = storeFileName.lastIndexOf('.');
                                String newFileName;
                                if (lastDotIndex > 0) {
                                    newFileName = storeFileName.substring(0, lastDotIndex) + " (" + count + ")" + storeFileName.substring(lastDotIndex);
                                } else {
                                    newFileName = storeFileName + " (" + count + ")";
                                }
                                cacheFileFinal = new File(storePath, newFileName);
                                count++;
                            }
                            if (needsUniqueDocumentName) reservedDocumentFile = cacheFileFinal;
                        }
                    }
                    leaseLocalFile(cacheFileFinal);
                    renamed = source.renameTo(cacheFileFinal);
                } catch (Exception e) {
                    renamed = false;
                    FileLog.e(e);
                }
            }
            renamed = renamed && cacheFileFinal.isFile() && cacheFileFinal.length() == finalLength;
            if (!renamed && renameRetryCount >= 2 && source.isFile()
                    && (!needsUniqueDocumentName || reservedDocumentFile != null)) {
                try {
                    renamed = copyLocalFileToFinal(source, finalLength)
                            && cacheFileFinal.isFile() && cacheFileFinal.length() == finalLength;
                    if (renamed && !source.equals(cacheFileFinal)) source.delete();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            if (!renamed) {
                if (reservedDocumentFile != null) reservedDocumentFile.delete();
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.e("unable to rename temp = " + source + " to final = " + cacheFileFinal + " retry = " + renameRetryCount);
                }
                renameRetryCount++;
                if (renameRetryCount < 3) {
                    localFileRetryPending = true;
                    LocalFileTask retry = new LocalFileTask(() -> {
                        if (!isLocalFileUseCurrent(generation) || state != stateFinished) return;
                        try {
                            localFileRetryPending = false;
                            state = stateDownloading;
                            onFinishLoadingFile(increment, FINISH_CODE_DEFAULT, false);
                        } catch (Exception e) {
                            onFail(false, 0);
                        }
                    });
                    if (!postLocalFileTask(retry, true, 200)) failLocalFileFinalization(generation);
                    return;
                }
                if (!source.isFile() || source.length() != finalLength) {
                    failLocalFileFinalization(generation);
                    return;
                }
                cacheFileFinal = source;
                cacheFileFinalReady = false;
            } else {
                cacheFileFinalReady = true;
                if (pathSaveData != null) delegate.saveFilePath(pathSaveData, cacheFileFinal);
            }
        }
        final File finalFile = cacheFileFinal;
        if (finalFile == null || !finalFile.isFile()) {
            failLocalFileFinalization(generation);
            return;
        }
        localFilePublished = true;
        LocalFileTask finished = new LocalFileTask(() -> finishLocalFileOnStage(increment, generation, finalFile));
        if (!postLocalFileTask(finished, true, 0)) failLocalFileFinalization(generation);
    }

    private boolean canUseSharedCanonicalFile() {
        if (!(location instanceof TLGen_InputFileLocation_inputDocumentFileLocation) || webLocation != null
                || key != null || encryptFile || ungzip || localSourceWasCompressed || pathSaveData != null
                || parentObject instanceof TLRPC.TL_theme || isPreloadVideoOperation || preloadFinished
                || preloadPrefixSize != 0 || totalBytesCount <= 0 || downloadedBytes != totalBytesCount
                || initialDatacenterId <= 0 || cacheFileFinal == null || storePath == null) return false;
        TLGen_InputFileLocation_inputDocumentFileLocation document = (TLGen_InputFileLocation_inputDocumentFileLocation) location;
        if (document.id == 0 || document.thumb_size != null && !document.thumb_size.isEmpty()) return false;
        String expectedName = initialDatacenterId + "_" + document.id + ext;
        if (!expectedName.equals(fileName) || !expectedName.equals(storeFileName)
                || !new File(storePath, expectedName).equals(cacheFileFinal)) return false;
        boolean defaultDirectory = false;
        for (int type : new int[] { FileLoader.MEDIA_DIR_CACHE, FileLoader.MEDIA_DIR_IMAGE,
                FileLoader.MEDIA_DIR_AUDIO, FileLoader.MEDIA_DIR_VIDEO, FileLoader.MEDIA_DIR_DOCUMENT }) {
            File directory = FileLoader.getDirectory(type);
            if (directory != null && directory.equals(storePath)) {
                defaultDirectory = true;
                break;
            }
        }
        return defaultDirectory && cacheFileFinal.isFile() && cacheFileFinal.length() == totalBytesCount;
    }

    private boolean copyLocalFileToFinal(File source, long length) {
        File staging = null;
        boolean created = false;
        try {
            File directory = cacheFileFinal.getParentFile();
            for (int attempt = 0; attempt < 8 && !created; attempt++) {
                staging = new File(directory, ".ng-download-" + UUID.randomUUID() + ".part");
                leaseLocalFile(staging);
                created = staging.createNewFile();
            }
            if (!created || !AndroidUtilities.copyFile(source, staging)
                    || !staging.isFile() || staging.length() != length) return false;
            return staging.renameTo(cacheFileFinal)
                    && cacheFileFinal.isFile() && cacheFileFinal.length() == length;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        } finally {
            if (created && staging != null) {
                try {
                    staging.delete();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    private void finishLocalFileOnStage(boolean increment, long generation, File finalFile) {
        synchronized (localFileIoLock) {
            finishLocalFileOnStageLocked(increment, generation, finalFile);
        }
    }

    private void finishLocalFileOnStageLocked(boolean increment, long generation, File finalFile) {
        if (!isLocalFileUseCurrent(generation) || state != stateFinished) return;
        try {
            if (finalFile == null || !finalFile.isFile()) {
                onFail(false, 0);
                return;
            }
            notifyStreamListeners();
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("finished downloading file to " + finalFile + " time = " + (System.currentTimeMillis() - startTime) + " dc = " + datacenterId + " size = " + AndroidUtilities.formatFileSize(totalBytesCount));
            }
            if (increment) {
                if (currentType == ConnectionsManager.FileTypeAudio) {
                    StatsController.getInstance(currentAccount).incrementReceivedItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_AUDIOS, 1);
                } else if (currentType == ConnectionsManager.FileTypeVideo) {
                    StatsController.getInstance(currentAccount).incrementReceivedItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_VIDEOS, 1);
                } else if (currentType == ConnectionsManager.FileTypePhoto) {
                    StatsController.getInstance(currentAccount).incrementReceivedItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_PHOTOS, 1);
                } else if (currentType == ConnectionsManager.FileTypeFile) {
                    if (ext != null && (ext.toLowerCase().endsWith("mp3") || ext.toLowerCase().endsWith("m4a"))) {
                        StatsController.getInstance(currentAccount).incrementReceivedItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_MUSIC, 1);
                    } else {
                        StatsController.getInstance(currentAccount).incrementReceivedItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_FILES, 1);
                    }
                }
            }
            delegate.didFinishLoadingFile(FileLoadOperation.this, finalFile);
        } finally {
            finishLocalFileUse(generation);
        }
    }

    private void delayRequestInfo(RequestInfo requestInfo) {
        delayedRequestInfos.add(requestInfo);
        if (requestInfo.response != null) {
            requestInfo.response.disableFree = true;
        } else if (requestInfo.responseWeb != null) {
            requestInfo.responseWeb.disableFree = true;
        } else if (requestInfo.responseCdn != null) {
            requestInfo.responseCdn.disableFree = true;
        }
    }

    private long findNextPreloadDownloadOffset(long atomOffset, long partOffset, NativeByteBuffer partBuffer) {
        int partSize = partBuffer.limit();
        while (true) {
            if (atomOffset < partOffset - (preloadTempBuffer != null ? 16 : 0) || atomOffset >= partOffset + partSize) {
                return 0;
            }
            if (atomOffset >= partOffset + partSize - 16) {
                long count = partOffset + partSize - atomOffset;
                if (count > Integer.MAX_VALUE) {
                    throw new RuntimeException("!!!");
                }
                preloadTempBufferCount = (int) count;
                long position = partBuffer.limit() - preloadTempBufferCount;

                partBuffer.position((int) position);
                partBuffer.readBytes(preloadTempBuffer, 0, preloadTempBufferCount, false);
                return partOffset + partSize;
            }
            if (preloadTempBufferCount != 0) {
                partBuffer.position(0);
                partBuffer.readBytes(preloadTempBuffer, preloadTempBufferCount, 16 - preloadTempBufferCount, false);
                preloadTempBufferCount = 0;
            } else {
                long count = atomOffset - partOffset;
                if (count > Integer.MAX_VALUE) {
                    throw new RuntimeException("!!!");
                }
                partBuffer.position((int) count);
                partBuffer.readBytes(preloadTempBuffer, 0, 16, false);
            }
            int atomSize = (((int) preloadTempBuffer[0] & 0xFF) << 24) + (((int) preloadTempBuffer[1] & 0xFF) << 16) + (((int) preloadTempBuffer[2] & 0xFF) << 8) + ((int) preloadTempBuffer[3] & 0xFF);

            if (atomSize == 0) {
                return 0;
            } else if (atomSize == 1) {
                atomSize = (((int) preloadTempBuffer[12] & 0xFF) << 24) + (((int) preloadTempBuffer[13] & 0xFF) << 16) + (((int) preloadTempBuffer[14] & 0xFF) << 8) + ((int) preloadTempBuffer[15] & 0xFF);
            }
            if (preloadTempBuffer[4] == 'm' && preloadTempBuffer[5] == 'o' && preloadTempBuffer[6] == 'o' && preloadTempBuffer[7] == 'v') {
                return -atomSize;
            }
            if (atomSize + atomOffset >= partOffset + partSize) {
                return atomSize + atomOffset;
            }
            atomOffset += atomSize;
        }
    }

    private long alignStreamOffset(long offset) {
        return isCdn ? offset / CDN_PART_SIZE * CDN_PART_SIZE : offset;
    }

    private void alignRangesToCdnParts() throws IOException {
        if (notLoadedBytesRanges == null) {
            requestedBytesCount = downloadedBytes = downloadedBytes / CDN_PART_SIZE * CDN_PART_SIZE;
            fileOutputStream.seek(downloadedBytes);
            return;
        }
        final ArrayList<Range> ranges = new ArrayList<>(notLoadedBytesRanges);
        Collections.sort(ranges, (a, b) -> Long.compare(a.start, b.start));
        notLoadedBytesRanges.clear();
        notRequestedBytesRanges.clear();
        downloadedBytes = totalBytesCount;
        Range last = null;
        for (int a = 0; a < ranges.size(); a++) {
            final Range range = ranges.get(a);
            final long start = range.start / CDN_PART_SIZE * CDN_PART_SIZE;
            final long end = Math.min(totalBytesCount, (range.end + CDN_PART_SIZE - 1) / CDN_PART_SIZE * CDN_PART_SIZE);
            if (end <= start) {
                continue;
            }
            if (last != null && start <= last.end) {
                if (end > last.end) {
                    last = new Range(last.start, end);
                    notLoadedBytesRanges.set(notLoadedBytesRanges.size() - 1, last);
                }
            } else {
                notLoadedBytesRanges.add(last = new Range(start, end));
            }
        }
        for (int a = 0; a < notLoadedBytesRanges.size(); a++) {
            final Range range = notLoadedBytesRanges.get(a);
            notRequestedBytesRanges.add(new Range(range.start, range.end));
            downloadedBytes -= range.end - range.start;
        }
        requestedBytesCount = downloadedBytes;
        copyNotLoadedRanges();
    }

    private int getCdnChunkSize(long offset) {
        if (currentDownloadChunkSize > CDN_PART_SIZE && offset % currentDownloadChunkSize == 0) {
            if (notRequestedBytesRanges == null) {
                return currentDownloadChunkSize;
            }
            final long end = Math.min(totalBytesCount, offset + currentDownloadChunkSize);
            for (int a = 0; a < notRequestedBytesRanges.size(); a++) {
                final Range range = notRequestedBytesRanges.get(a);
                if (range.start <= offset && range.end >= end) {
                    return currentDownloadChunkSize;
                }
            }
        }
        return CDN_PART_SIZE;
    }

    private long findCdnPartWithoutHash(long offset, int size) {
        for (long part = offset; part < offset + size; part += CDN_PART_SIZE) {
            if (cdnHashes == null || !cdnHashes.containsKey(part)) {
                return part;
            }
        }
        return -1;
    }

    private boolean checkCdnHashes(ByteBuffer buffer, long offset, int size) {
        final byte[] bytes = new byte[size];
        final ByteBuffer source = buffer.duplicate();
        source.position(0);
        source.get(bytes);
        for (int a = 0; a < size; a += CDN_PART_SIZE) {
            final byte[] sha256 = Utilities.computeSHA256(bytes, a, Math.min(CDN_PART_SIZE, size - a));
            final TLGen_FileHash hash = cdnHashes.remove(offset + a);
            if (hash == null || !Arrays.equals(sha256, hash.hash)) {
                return false;
            }
        }
        return true;
    }

    private boolean canFinishAt(RequestInfo requestInfo) {
        return !requestInfo.isCdn || totalBytesCount <= 0 && (cdnHashes == null || !cdnHashes.containsKey(requestInfo.offset));
    }

    private void onInvalidCdnResponse(RequestInfo requestInfo) {
        if (BuildVars.LOGS_ENABLED) {
            FileLog.e("invalid cdn response " + fileName + " offset = " + requestInfo.offset);
        }
        onFail(false, 0);
        cacheFileTemp.delete();
    }

    private void requestFileOffsets(long offset) {
        if (requestingCdnOffsets) {
            return;
        }
        TLMethod_upload_getCdnFileHashes req = new TLMethod_upload_getCdnFileHashes();
        req.file_token = cdnToken;
        req.offset = offset;
        sendCdnAuxRequest(true, req, (auxRequest, response, error) -> {
            if (state != stateDownloading && state != stateCancelling) {
                return;
            }
            if (error != null) {
                onFail(false, 0);
            } else if (response instanceof Vector) {
                if (!finishCdnAuxRequest(auxRequest) || !isCdnAuxScopeCurrent(auxRequest)) return;
                final Vector<TLGen_FileHash> vector = (Vector) response;
                if (!vector.objects.isEmpty()) {
                    if (cdnHashes == null) {
                        cdnHashes = new HashMap<>();
                    }
                    for (int a = 0; a < vector.objects.size(); a++) {
                        final TLGen_FileHash hash = vector.objects.get(a);
                        cdnHashes.put(hash.offset, hash);
                    }
                }
                if (cdnHashes == null || !cdnHashes.containsKey(offset)) {
                    onFail(false, 0);
                    return;
                }
                for (int a = 0; a < delayedRequestInfos.size(); a++) {
                    RequestInfo delayedRequestInfo = delayedRequestInfos.get(a);
                    if (notLoadedBytesRanges != null || downloadedBytes == delayedRequestInfo.offset) {
                        delayedRequestInfos.remove(a);
                        if (!processRequestResult(delayedRequestInfo, null)) {
                            if (delayedRequestInfo.response != null) {
                                delayedRequestInfo.response.disableFree = false;
                                delayedRequestInfo.response.freeResources();
                            } else if (delayedRequestInfo.responseWeb != null) {
                                delayedRequestInfo.responseWeb.disableFree = false;
                                delayedRequestInfo.responseWeb.freeResources();
                            } else if (delayedRequestInfo.responseCdn != null) {
                                delayedRequestInfo.responseCdn.disableFree = false;
                                delayedRequestInfo.responseCdn.freeResources();
                            }
                        }
                        break;
                    }
                }
            }
        });
    }

    protected boolean processRequestResult(RequestInfo requestInfo, TLRPC.TL_error error) {
        if (state != stateDownloading && state != stateCancelling) {
            if (BuildVars.DEBUG_VERSION && state == stateFinished) {
                FileLog.e(new FileLog.IgnoreSentException("trying to write to finished file " + fileName + " offset " + requestInfo.offset + " " + totalBytesCount + " reqToken="+requestInfo.requestToken+" (state=" + state + ")"));
            }
            return false;
        }
        final int requestToken = requestInfo.requestToken;
        requestInfos.remove(requestInfo);
        AndroidUtilities.runOnUIThread(() -> uiRequestTokens.remove((Integer) requestToken));
        if (error == null) {
            try {
                if (notLoadedBytesRanges == null && downloadedBytes != requestInfo.offset) {
                    delayRequestInfo(requestInfo);
                    return false;
                }
                NativeByteBuffer bytes;
                if (requestInfo.response != null) {
                    bytes = requestInfo.response.bytes;
                } else if (requestInfo.responseWeb != null) {
                    bytes = requestInfo.responseWeb.bytes;
                } else if (requestInfo.responseCdn != null) {
                    bytes = requestInfo.responseCdn.bytes;
                } else {
                    bytes = null;
                }
                if (bytes == null || bytes.limit() == 0) {
                    if (!canFinishAt(requestInfo)) {
                        onInvalidCdnResponse(requestInfo);
                        return false;
                    }
                    onFinishLoadingFile(true, FINISH_CODE_DEFAULT, false);
                    return false;
                }
                int currentBytesSize = bytes.limit();
                if (!requestInfo.isCdn && notLoadedBytesRanges != null && !isPreloadVideoOperation
                        && currentBytesSize != Math.min(requestInfo.chunkSize, totalBytesCount - requestInfo.offset)) {
                    onFail(false, 0);
                    return false;
                }
                if (requestInfo.isCdn) {
                    if (currentBytesSize > requestInfo.chunkSize) {
                        onInvalidCdnResponse(requestInfo);
                        return false;
                    }
                    final long partWithoutHash = findCdnPartWithoutHash(requestInfo.offset, currentBytesSize);
                    if (partWithoutHash >= 0) {
                        delayRequestInfo(requestInfo);
                        requestFileOffsets(partWithoutHash);
                        return true;
                    }
                }

                if (requestInfo.responseCdn != null) {
                    long offset = requestInfo.offset / 16;
                    cdnIv[15] = (byte) (offset & 0xff);
                    cdnIv[14] = (byte) ((offset >> 8) & 0xff);
                    cdnIv[13] = (byte) ((offset >> 16) & 0xff);
                    cdnIv[12] = (byte) ((offset >> 24) & 0xff);
                    Utilities.aesCtrDecryption(bytes.buffer, cdnKey, cdnIv, 0, bytes.limit());
                    if (!checkCdnHashes(bytes.buffer, requestInfo.offset, currentBytesSize)) {
                        onInvalidCdnResponse(requestInfo);
                        return false;
                    }
                }

                boolean finishedDownloading;
                boolean finishPreload = false;
                if (isPreloadVideoOperation) {
                    preloadStream.writeLong(requestInfo.offset);
                    preloadStream.writeLong(currentBytesSize);
                    preloadStreamFileOffset += 16;
                    FileChannel channel = preloadStream.getChannel();
                    channel.write(bytes.buffer);
                    recordSuccessfulTransportChunk(requestInfo);
                    if (BuildVars.DEBUG_VERSION) {
                        FileLog.d("save preload file part " + cacheFilePreload + " offset " + requestInfo.offset + " size " + currentBytesSize);
                    }
                    if (preloadedBytesRanges == null) {
                        preloadedBytesRanges = new HashMap<>();
                    }
                    preloadedBytesRanges.put(requestInfo.offset, new PreloadRange(preloadStreamFileOffset, currentBytesSize));

                    totalPreloadedBytes += currentBytesSize;
                    preloadStreamFileOffset += currentBytesSize;

                    if (moovFound == 0) {
                        long offset = findNextPreloadDownloadOffset(nextAtomOffset, requestInfo.offset, bytes);
                        if (offset < 0) {
                            offset *= -1;
                            nextPreloadDownloadOffset += currentDownloadChunkSize;
                            if (nextPreloadDownloadOffset < totalBytesCount / 2) {
                                preloadNotRequestedBytesCount = foundMoovSize = preloadMaxBytes / 2 + offset;
                                moovFound = 1;
                            } else {
                                preloadNotRequestedBytesCount = foundMoovSize = preloadMaxBytes;
                                moovFound = 2;
                            }
                            nextPreloadDownloadOffset = -1;
                        } else {
                            nextPreloadDownloadOffset += currentDownloadChunkSize;
                        }
                        nextAtomOffset = offset;
                    }
                    preloadStream.writeLong(foundMoovSize);
                    preloadStream.writeLong(nextPreloadDownloadOffset);
                    preloadStream.writeLong(nextAtomOffset);
                    preloadStreamFileOffset += 24;
                    finishedDownloading = nextPreloadDownloadOffset == 0 || moovFound != 0 && foundMoovSize < 0 || totalPreloadedBytes > preloadMaxBytes || nextPreloadDownloadOffset >= totalBytesCount;
                    if (finishedDownloading) {
                        preloadStream.seek(0);
                        preloadStream.write((byte) 1);
                    } else if (moovFound != 0) {
                        foundMoovSize -= currentDownloadChunkSize;
                    }
                } else {
                    downloadedBytes += currentBytesSize;
                    if (totalBytesCount > 0) {
                        finishedDownloading = downloadedBytes >= totalBytesCount || (preloadPrefixSize > 0 && downloadedBytes >= preloadPrefixSize && canFinishPreload() && requestInfos.isEmpty());
                        if (downloadedBytes < totalBytesCount) {
                            finishPreload = true;
                        }
                    } else {
                        finishedDownloading = currentBytesSize != requestInfo.chunkSize || (totalBytesCount == downloadedBytes || downloadedBytes % requestInfo.chunkSize != 0) && (totalBytesCount <= 0 || totalBytesCount <= downloadedBytes);
                    }
                    if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                        FileLog.d(cacheFileFinal.getName() + " downloadedBytes=" + downloadedBytes + " total=" + totalBytesCount + " " + finishedDownloading + " " + finishPreload);
                    }
                    if (key != null) {
                        Utilities.aesIgeEncryption(bytes.buffer, key, iv, false, true, 0, bytes.limit());
                        if (finishedDownloading && bytesCountPadding != 0) {
                            long limit = bytes.limit() - bytesCountPadding;
                            if (BuildVars.DEBUG_VERSION && limit > Integer.MAX_VALUE) {
                                throw new RuntimeException("Out of limit" + limit);
                            }
                            bytes.limit((int) (limit));
                        }
                    }
                    if (encryptFile) {
                        long offset = requestInfo.offset / 16;
                        encryptIv[15] = (byte) (offset & 0xff);
                        encryptIv[14] = (byte) ((offset >> 8) & 0xff);
                        encryptIv[13] = (byte) ((offset >> 16) & 0xff);
                        encryptIv[12] = (byte) ((offset >> 24) & 0xff);
                        Utilities.aesCtrDecryption(bytes.buffer, encryptKey, encryptIv, 0, bytes.limit());
                    }

                    if (notLoadedBytesRanges != null) {
                        fileOutputStream.seek(requestInfo.offset);
                        if (BuildVars.DEBUG_VERSION) {
                            FileLog.d("save file part " + fileName + " offset=" + requestInfo.offset + " chunk_size=" + currentDownloadChunkSize + " isCdn=" + isCdn);
                        }
                    }
                    FileChannel channel = fileOutputStream.getChannel();
                    while (bytes.buffer.hasRemaining()) {
                        if (channel.write(bytes.buffer) <= 0) throw new java.io.IOException("Incomplete file write");
                    }
                    addPart(notLoadedBytesRanges, requestInfo.offset, requestInfo.offset + currentBytesSize, true);
                    if (state != stateDownloading && state != stateCancelling) return false;
                    recordSuccessfulTransportChunk(requestInfo);
                    if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                        FileLog.d(fileName + " add part " + requestInfo.offset + " " + (requestInfo.offset + currentBytesSize));
                        FileLog.d(fileName + " notLoadedBytesRanges=" + notLoadedBytesRanges);
                    }
                    if (fiv != null) {
                        fiv.seek(0);
                        fiv.write(iv);
                    }
                    if (totalBytesCount > 0 && state == stateDownloading) {
                        copyNotLoadedRanges();
                        delegate.didChangedLoadProgress(FileLoadOperation.this, downloadedBytes, totalBytesCount);
                    }
                }

                for (int a = 0; a < delayedRequestInfos.size(); a++) {
                    RequestInfo delayedRequestInfo = delayedRequestInfos.get(a);
                    if (notLoadedBytesRanges != null || downloadedBytes == delayedRequestInfo.offset) {
                        delayedRequestInfos.remove(a);
                        if (!processRequestResult(delayedRequestInfo, null)) {
                            if (delayedRequestInfo.response != null) {
                                delayedRequestInfo.response.disableFree = false;
                                delayedRequestInfo.response.freeResources();
                            } else if (delayedRequestInfo.responseWeb != null) {
                                delayedRequestInfo.responseWeb.disableFree = false;
                                delayedRequestInfo.responseWeb.freeResources();
                            } else if (delayedRequestInfo.responseCdn != null) {
                                delayedRequestInfo.responseCdn.disableFree = false;
                                delayedRequestInfo.responseCdn.freeResources();
                            }
                        }
                        break;
                    }
                }

                if (finishedDownloading) {
                    onFinishLoadingFile(true, FINISH_CODE_DEFAULT, finishPreload);
                } else if (state != stateCanceled && state != stateCancelling) {
                    startDownloadRequest(requestInfo.connectionType);
                }
            } catch (Exception e) {
                FileLog.e(e, !AndroidUtilities.isFilNotFoundException(e) && !AndroidUtilities.isENOSPC(e));
                if (AndroidUtilities.isENOSPC(e)) {
                    onFail(false, -1);
                } else if (AndroidUtilities.isEROFS(e)) {
                    SharedConfig.checkSdCard(cacheFileFinal);
                    onFail(true, -1);
                } else {
                    onFail(false, 0);
                }
            }
        } else {
            if (ConnectionsManager.RESPONSE_DESERIALIZATION_FAILED.equals(error.text)) {
                if (!recoverFromCorruptDownloadResponse(requestInfo)) {
                    onFail(false, 0);
                }
            } else if (error.text.contains("LIMIT_INVALID") && !requestInfo.forceSmallChunk) {
                if (requestInfo.whenCancelled != null) {
                    requestInfo.whenCancelled.run();
                }
                boolean sequential = !isPreloadVideoOperation && notRequestedBytesRanges == null;
                if (sequential) {
                    requestInfos.add(requestInfo);
                    clearOperation(requestInfo, false, false);
                } else {
                    requestedBytesCount -= requestInfo.chunkSize;
                    if (isPreloadVideoOperation) {
                        if (!hasPreloadRangeOwner(requestInfo.offset) && requestedPreloadedBytesRanges != null) {
                            requestedPreloadedBytesRanges.remove(requestInfo.offset);
                        }
                        preloadNotRequestedBytesCount += requestInfo.chunkSize;
                    } else {
                        removePart(notRequestedBytesRanges, requestInfo.offset, requestInfo.offset + requestInfo.chunkSize);
                    }
                }
                if (!forceSmallChunk) {
                    forceSmallChunk = true;
                    currentDownloadChunkSize =  1024 * 32;
                    currentMaxDownloadRequests = 4;
                }
                if (state == stateDownloading && !paused) {
                    if (sequential) {
                        if (!postDownloadRestart()) onFail(false, 0);
                    } else {
                        startDownloadRequest(requestInfo.connectionType);
                    }
                }
            } else if (!requestInfo.isCdn && error.text.contains("FILE_MIGRATE_")) {
                String errorMsg = error.text.replace("FILE_MIGRATE_", "");
                Scanner scanner = new Scanner(errorMsg);
                scanner.useDelimiter("");
                Integer val;
                try {
                    val = scanner.nextInt();
                } catch (Exception e) {
                    val = null;
                }
                if (val == null) {
                    onFail(false, 0);
                } else {
                    datacenterId = val;
                    requestedBytesCount = downloadedBytes = 0;
                    startDownloadRequest(requestInfo.connectionType);
                }
            } else if (error.text.contains("OFFSET_INVALID")) {
                if (downloadedBytes % currentDownloadChunkSize == 0 && canFinishAt(requestInfo)) {
                    try {
                        onFinishLoadingFile(true, FINISH_CODE_DEFAULT, false);
                    } catch (Exception e) {
                        FileLog.e(e);
                        onFail(false, 0);
                    }
                } else {
                    onFail(false, 0);
                }
            } else if (error.text.contains("RETRY_LIMIT")) {
                onFail(false, 2);
            } else {
                if (BuildVars.LOGS_ENABLED) {
                    if (location != null) {
                        if (location instanceof TLGen_InputFileLocation_inputPeerPhotoFileLocation) {
                            FileLog.e(error.text + " " + location + " peer_did = " + DialogObject.getPeerDialogId(((TLGen_InputFileLocation_inputPeerPhotoFileLocation) location).peer) + " peer_access_hash=" + ((TLGen_InputFileLocation_inputPeerPhotoFileLocation) location).peer.access_hash + " photo_id=" + ((TLGen_InputFileLocation_inputPeerPhotoFileLocation) location).photo_id + " big=" + ((TLGen_InputFileLocation_inputPeerPhotoFileLocation) location).big);
                        } else {
                            FileLog.e(error.text + " " + location + " id = " + location.id + " local_id = " + location.local_id + " access_hash = " + location.access_hash + " volume_id = " + location.volume_id + " secret = " + location.secret);
                        }
                    } else if (webLocation != null) {
                        FileLog.e(error.text + " " + webLocation + " id = " + fileName);
                    }
                }
                onFail(false, 0);
            }
        }
        return false;
    }

    private boolean recoverFromCorruptDownloadResponse(RequestInfo failedRequest) {
        transportRecoveryAttempts++;
        if (transportRecoveryAttempts > MAX_TRANSPORT_RECOVERY_ATTEMPTS) {
            return false;
        }
        transportRecoverySuccessesRemaining = TRANSPORT_RECOVERY_SUCCESS_CHUNKS;
        if (transportRecoveryAttempts == MAX_TRANSPORT_RECOVERY_ATTEMPTS) {
            transportSafeWindowLocked = true;
        }

        final int failedConnectionType = failedRequest.connectionType;
        final int failedDatacenterId = isCdn ? cdnDatacenterId : datacenterId;

        failedRequest.requestToken = 0;
        failedRequest.cancelling = false;
        failedRequest.cancelled = false;
        requestInfos.add(failedRequest);
        clearOperation(null, false, false);

        currentDownloadChunkSize = CDN_PART_SIZE;
        currentMaxDownloadRequests = 4;
        if (BuildVars.LOGS_ENABLED) {
            FileLog.e("download response parse failed; rebuilding window attempt="
                    + transportRecoveryAttempts + " dc=" + failedDatacenterId
                    + " connection=" + failedConnectionType);
        }
        return postDownloadRestart();
    }

    private void recordSuccessfulTransportChunk(RequestInfo requestInfo) {
        if (requestInfo.requestToken != 0 && transportRecoverySuccessesRemaining > 0) {
            transportRecoverySuccessesRemaining--;
        }
    }

    private boolean canFinishPreload() {
        return isStory && priority < FileLoader.PRIORITY_HIGH;
    }

    protected void onFail(boolean thread, final int reason) {
        final long generation = getLocalFileGeneration();
        LocalFileTask failedScope = new LocalFileTask(() -> {
            synchronized (localFileIoLock) {
                if (generation != getLocalFileGeneration()) return;
                retireCdnAuxRequests(generation);
                localFileRetryPending = false;
                localFilePublished = false;
                state = reason == 1 ? stateCanceled : stateFailed;
                cleanup();
            }
            if (delegate != null && BuildVars.LOGS_ENABLED) {
                long time = startTime == 0 ? 0 : (System.currentTimeMillis() - startTime);
                if (reason == 1) {
                    FileLog.d("cancel downloading file to " + cacheFileFinal + " time = " + time + " dc = " + datacenterId + " size = " + AndroidUtilities.formatFileSize(totalBytesCount));
                } else {
                    FileLog.d("failed downloading file to " + cacheFileFinal + " reason = " + reason + " time = " + time + " dc = " + datacenterId + " size = " + AndroidUtilities.formatFileSize(totalBytesCount));
                }
            }
            Runnable failed = () -> {
                if (generation != getLocalFileGeneration()) return;
                if (delegate != null) delegate.didFailedLoadingFile(FileLoadOperation.this, reason);
                notifyStreamListeners();
            };
            if (!thread || !postLocalFileTask(new LocalFileTask(failed), true, 0)) {
                failed.run();
            }
        });
        try {
            failedScope.run();
        } finally {
            finishLocalFileUse(generation);
        }
    }

    private long downloadWindowGeneration;

    private boolean postDownloadRestart() {
        final long generation = getLocalFileGeneration();
        final long window = downloadWindowGeneration;
        final int account = currentAccount;
        return postLocalFileTask(new LocalFileTask(() -> {
            if (window != downloadWindowGeneration || currentAccount != account || state != stateDownloading
                    || paused || !isRequestOwnerCurrent() || !isLocalFileUseCurrent(generation)) return;
            synchronized (cdnAuxLock) {
                if (cdnAuxTerminal || cdnAuxGeneration != generation) return;
            }
            startDownloadRequest(-1);
        }), true, 0);
    }

    private void clearOperation(RequestInfo currentInfo, boolean preloadChanged, boolean acceptChunksAfterCancel) {
        downloadWindowGeneration++;
        long minOffset = Long.MAX_VALUE;
        for (int a = 0; a < requestInfos.size(); a++) {
            RequestInfo info = requestInfos.get(a);
            minOffset = Math.min(info.offset, minOffset);
            if (isPreloadVideoOperation) {
                requestedPreloadedBytesRanges.remove(info.offset);
            } else {
                removePart(notRequestedBytesRanges, info.offset, info.offset + info.chunkSize);
            }
            if (currentInfo == info) {
                continue;
            }
            if (info.requestToken != 0) {
                info.cancelling = true;
                if (acceptChunksAfterCancel) {
                    cancelledRequestInfos.add(info);
                    info.whenCancelled = () -> {
                        info.whenCancelled = null;
                        cancelledRequestInfos.remove(info);
                        info.cancelled = true;
                    };
                    ConnectionsManager.getInstance(currentAccount).cancelRequest(info.requestToken, true, () -> {
                        if (info.whenCancelled != null) {
                            info.whenCancelled.run();
                        }
                    });
                } else {
                    ConnectionsManager.getInstance(currentAccount).cancelRequest(info.requestToken, true);
                    info.cancelled = true;
                }
            }
        }
        requestInfos.clear();
        AndroidUtilities.runOnUIThread(() -> uiRequestTokens.clear());
        for (int a = 0; a < delayedRequestInfos.size(); a++) {
            RequestInfo info = delayedRequestInfos.get(a);
            if (isPreloadVideoOperation) {
                requestedPreloadedBytesRanges.remove(info.offset);
            } else {
                removePart(notRequestedBytesRanges, info.offset, info.offset + info.chunkSize);
            }
            if (info.response != null) {
                info.response.disableFree = false;
                info.response.freeResources();
            } else if (info.responseWeb != null) {
                info.responseWeb.disableFree = false;
                info.responseWeb.freeResources();
            } else if (info.responseCdn != null) {
                info.responseCdn.disableFree = false;
                info.responseCdn.freeResources();
            }
            minOffset = Math.min(info.offset, minOffset);
        }
        delayedRequestInfos.clear();
        requestsCount = 0;
        if (!preloadChanged && isPreloadVideoOperation) {
            requestedBytesCount = totalPreloadedBytes;
        } else if (notLoadedBytesRanges == null) {
            requestedBytesCount = downloadedBytes = minOffset;
        }
    }

    private void requestReference(RequestInfo requestInfo) {
        if (requestingReference) {
            return;
        }
        clearOperation(null, false, false);
        requestingReference = true;
        requestedReference = true;
        if (parentObject instanceof MessageObject) {
            MessageObject messageObject = (MessageObject) parentObject;
            if (messageObject.getId() < 0 && messageObject.messageOwner != null && messageObject.messageOwner.media != null && messageObject.messageOwner.media.webpage != null) {
                parentObject = messageObject.messageOwner.media.webpage;
                isStory = false;
            }
        }
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("debug_loading: " + cacheFileFinal.getName() + " file reference expired ");
        }
        FileRefController.getInstance(currentAccount).requestReference(parentObject, location, this, requestInfo);
    }

    private boolean hasPreloadRangeOwner(long offset) {
        if (preloadedBytesRanges != null && preloadedBytesRanges.containsKey(offset)) return true;
        for (RequestInfo pending : requestInfos) {
            if (pending.offset == offset) return true;
        }
        for (RequestInfo pending : delayedRequestInfos) {
            if (pending.offset == offset) return true;
        }
        return false;
    }

    private void onNotRunningRequestCancelled(RequestInfo requestInfo, int connectionType) {
        final int token = requestInfo.requestToken;
        AndroidUtilities.runOnUIThread(() -> uiRequestTokens.remove((Integer) token));
        if (!isPreloadVideoOperation && notRequestedBytesRanges == null) {
            clearOperation(requestInfo, false, false);
            if (state == stateDownloading && !paused) {
                if (!postDownloadRestart()) onFail(false, 0);
            }
            return;
        }
        requestInfos.remove(requestInfo);
        requestedBytesCount -= requestInfo.chunkSize;
        if (isPreloadVideoOperation) {
            if (!hasPreloadRangeOwner(requestInfo.offset) && requestedPreloadedBytesRanges != null) {
                requestedPreloadedBytesRanges.remove(requestInfo.offset);
            }
            preloadNotRequestedBytesCount += requestInfo.chunkSize;
        } else {
            removePart(notRequestedBytesRanges, requestInfo.offset, requestInfo.offset + requestInfo.chunkSize);
        }
        if (state == stateDownloading && !paused) {
            startDownloadRequest(connectionType);
        }
    }

    protected void startDownloadRequest(int useConnectionType) {
        Utilities.stageQueue.cancelRunnable(pacedDownloadRequest);
        if (BuildVars.DEBUG_PRIVATE_VERSION) {
            if (Utilities.stageQueue != null && Utilities.stageQueue.isReady() && Thread.currentThread() != Utilities.stageQueue) {
                throw new RuntimeException("Wrong thread!!!");
            }
        }
        if (refreshAdaptiveDownloadWindow()) {
            return;
        }
        if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
            FileLog.d(fileName + " startDownloadRequest");
        }
        if (paused || reuploadingCdn || state != stateDownloading || requestingReference ||
                (!isStory && streamPriorityStartOffset == 0 && (!nextPartWasPreloaded && (requestInfos.size() + delayedRequestInfos.size() >= currentMaxDownloadRequests))) ||
                (isPreloadVideoOperation && (requestedBytesCount > preloadMaxBytes || moovFound != 0 && requestInfos.size() > 0))) {
            if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                FileLog.d(fileName + " can't start request wrong state: paused=" + paused + " reuploadingCdn=" + reuploadingCdn + " state=" + state + " requestingReference=" + requestingReference);
            }
            return;
        }
        int count = 1;
        if (isStory) {
            count = Math.max(0, currentMaxDownloadRequests - requestInfos.size());
        } else {
            if (streamPriorityStartOffset == 0 && !nextPartWasPreloaded && (!isPreloadVideoOperation || moovFound != 0) && totalBytesCount > 0) {
                count = Math.max(0, currentMaxDownloadRequests - requestInfos.size() -
                        (useDownloadByteBudget ? delayedRequestInfos.size() : 0));
            }
        }

        if (downloadRequestPacer != null) {
            long delay = downloadRequestPacer.remainingDelay(SystemClock.uptimeMillis());
            if (delay > 0) {
                Utilities.stageQueue.postRunnable(pacedDownloadRequest, delay);
                return;
            }
            count = Math.min(count, 1);
        }

        if (!requestedReference) {
            if (FileRefController.getInstance(currentAccount).applyCachedFileReference(parentObject, location, this)) {
                FileLog.d(fileName + " before download updated file ref from file ref cache!");
            }
        }

        for (int a = 0; a < count; a++) {
            long downloadOffset;
            int requestSize = currentDownloadChunkSize;
            if (isPreloadVideoOperation) {
                if (moovFound != 0 && preloadNotRequestedBytesCount <= 0) {
                    if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                        FileLog.d(fileName + " can't start request: waiting moov");
                    }
                    return;
                }
                if (nextPreloadDownloadOffset == -1) {
                    downloadOffset = 0;
                    boolean found = false;
                    int tries = preloadMaxBytes / currentDownloadChunkSize + 2;
                    while (tries != 0) {
                        if (!requestedPreloadedBytesRanges.containsKey(downloadOffset)) {
                            found = true;
                            break;
                        }
                        downloadOffset += currentDownloadChunkSize;
                        if (downloadOffset > totalBytesCount) {
                            break;
                        }
                        if (moovFound == 2 && downloadOffset == currentDownloadChunkSize * 8) {
                            downloadOffset = (totalBytesCount - preloadMaxBytes / 2) / currentDownloadChunkSize * currentDownloadChunkSize;
                        }
                        tries--;
                    }
                    if (!found && requestInfos.isEmpty()) {
                        onFinishLoadingFile(false, FINISH_CODE_DEFAULT, false);
                    }
                } else {
                    downloadOffset = nextPreloadDownloadOffset;
                    if (hasPreloadRangeOwner(downloadOffset)) {
                        return;
                    }
                }
                if (requestedPreloadedBytesRanges == null) {
                    requestedPreloadedBytesRanges = new HashMap<>();
                }
                requestedPreloadedBytesRanges.put(downloadOffset, 1);
                if (BuildVars.DEBUG_VERSION) {
                    FileLog.d("start next preload from " + downloadOffset + " size " + totalBytesCount + " for " + cacheFilePreload);
                }
                preloadNotRequestedBytesCount -= currentDownloadChunkSize;
            } else {
                if (notRequestedBytesRanges != null) {
                    long streamOffset = alignStreamOffset(streamPriorityStartOffset != 0 ? streamPriorityStartOffset : streamStartOffset);
                    Range selected = null;
                    for (Range range : notRequestedBytesRanges) {
                        if (range.end > streamOffset) {
                            selected = range;
                            break;
                        }
                    }
                    if (selected == null) {
                        if (notRequestedBytesRanges.isEmpty()) break;
                        selected = notRequestedBytesRanges.get(0);
                        streamOffset = 0;
                    }
                    downloadOffset = Math.max(streamOffset, selected.start);
                    while (requestSize > MIN_PART_SIZE && (downloadOffset % requestSize != 0
                            || selected.end < totalBytesCount && requestSize > selected.end - downloadOffset)) {
                        requestSize /= 2;
                    }
                } else {
                    downloadOffset = requestedBytesCount;
                }
            }
            if (preloadPrefixSize > 0 && downloadOffset >= preloadPrefixSize && canFinishPreload()) {
                if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                    FileLog.d(fileName + " can't start request: preload finished");
                }
                break;
            }
            if (totalBytesCount > 0 && downloadOffset > 0 && downloadOffset >= totalBytesCount) {
                if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                    FileLog.d(fileName + " can't start request: loading finished");
                }
                break;
            }
            final int chunkSize = isCdn ? getCdnChunkSize(downloadOffset) : requestSize;
            if (!isPreloadVideoOperation && notRequestedBytesRanges != null) {
                addPart(notRequestedBytesRanges, downloadOffset, downloadOffset + chunkSize, false);
                if (BuildVars.LOGS_ENABLED && FULL_LOGS) {
                    FileLog.d(fileName + " add part " + downloadOffset + " " + (downloadOffset + chunkSize));
                    FileLog.d(fileName + " notRequestedBytesRanges=" + notRequestedBytesRanges);
                }
            }

            boolean isLast = totalBytesCount <= 0 || a == count - 1 || totalBytesCount > 0 && downloadOffset + chunkSize >= totalBytesCount;
            final TLMethod<?> request;
            int connectionType;
            if (useConnectionType == -1) {
                connectionType = ConnectionsManager.ConnectionTypeDownload | ((requestsCount & (downloadConnectionsCount - 1)) << 16);
            } else {
                connectionType = useConnectionType;
            }

            int flags = (isForceRequest ? ConnectionsManager.RequestFlagForceDownload : 0);
            if (useDownloadByteBudget) {
                flags |= ConnectionsManager.RequestFlagDownloadByteBudget;
                if (totalBytesCount < 20 * 1024) {
                    flags |= ConnectionsManager.RequestFlagSmallDownload;
                }
            }
            if (isCdn) {
                TLMethod_upload_getCdnFile req = new TLMethod_upload_getCdnFile();
                req.file_token = cdnToken;
                req.offset = downloadOffset;
                req.limit = chunkSize;
                request = req;
                flags |= ConnectionsManager.RequestFlagEnableUnauthorized;
            } else {
                if (webLocation != null) {
                    TLMethod_upload_getWebFile req = new TLMethod_upload_getWebFile();
                    req.location = webLocation;
                    req.offset = (int) downloadOffset;
                    req.limit = chunkSize;
                    request = req;
                } else {
                    TLMethod_upload_getFile req = new TLMethod_upload_getFile();
                    req.location = location;
                    req.offset = downloadOffset;
                    req.limit = chunkSize;
                    req.cdn_supported = !isPreloadVideoOperation;
                    request = req;
                }
            }
            requestedBytesCount += chunkSize;
            final RequestInfo requestInfo = new RequestInfo();
            requestInfos.add(requestInfo);
            requestInfo.offset = downloadOffset;
            requestInfo.chunkSize = chunkSize;
            requestInfo.isCdn = isCdn;
            requestInfo.forceSmallChunk = forceSmallChunk;
            requestInfo.connectionType = connectionType;

            if (!isCdn && !isPreloadVideoOperation && supportsPreloading && preloadStream != null && preloadedBytesRanges != null) {
                PreloadRange range = preloadedBytesRanges.get(requestInfo.offset);
                if (range != null && range.length == Math.min(chunkSize, totalBytesCount - downloadOffset)) {
                    requestInfo.response = new TLGen_upload_File_file();
                    try {
                        if (BuildVars.DEBUG_VERSION && range.length > Integer.MAX_VALUE) {
                            throw new RuntimeException("cast long to integer");
                        }
                        NativeByteBuffer buffer = new NativeByteBuffer((int) range.length);
                        preloadStream.seek(range.fileOffset);
                        while (buffer.buffer.hasRemaining()) {
                            if (preloadStream.getChannel().read(buffer.buffer) <= 0) throw new java.io.EOFException();
                        }
                        buffer.buffer.position(0);
                        requestInfo.response.bytes = buffer;
                        Utilities.stageQueue.postRunnable(() -> {
                            processRequestResult(requestInfo, null);
                            requestInfo.response.freeResources();
                        });
                        continue;
                    } catch (Exception ignore) {

                    }
                }
            }

            if (streamPriorityStartOffset != 0) {
                if (BuildVars.DEBUG_VERSION) {
                    FileLog.d("frame get offset = " + streamPriorityStartOffset);
                }
                streamPriorityStartOffset = 0;
                priorityRequestInfo = requestInfo;
            }
            if (location instanceof TLGen_InputFileLocation_inputPeerPhotoFileLocation) {
                TLGen_InputFileLocation_inputPeerPhotoFileLocation inputPeerPhotoFileLocation = (TLGen_InputFileLocation_inputPeerPhotoFileLocation) location;
                if (inputPeerPhotoFileLocation.photo_id == 0) {
                    requestReference(requestInfo);
                    continue;
                }
            }
            requestInfo.forceSmallChunk = forceSmallChunk;
            if (BuildVars.LOGS_ENABLED) {
                requestInfo.requestStartTime = System.currentTimeMillis();
            }
            flags |= ConnectionsManager.RequestFlagListenAfterCancel;
            int datacenterId = isCdn ? cdnDatacenterId : this.datacenterId;
            final int requestToken = requestInfo.requestToken = ConnectionsManager.getInstance(currentAccount).sendRequestSync(request, (response, error) -> {
                try {
                    if (state != stateDownloading && state != stateCancelling) {
                        return;
                    }
                    if (state == stateCancelling && (error != null ||
                            !(response instanceof TLGen_upload_File_file) &&
                            !(response instanceof TLGen_upload_WebFile) &&
                            !(response instanceof TLGen_upload_CdnFile_cdnFile))) {
                        return;
                    }
                    if (requestInfo.cancelled) {
                        FileLog.e("received chunk but definitely cancelled offset=" + requestInfo.offset + " size=" + requestInfo.chunkSize + " token=" + requestInfo.requestToken);
                        return;
                    }
                    if (requestInfo.cancelling) {
                        FileLog.e("received cancelled chunk after cancelRequests! offset=" + requestInfo.offset + " size=" + requestInfo.chunkSize + " token=" + requestInfo.requestToken);
                    }
                    if (!requestInfos.contains(requestInfo)) {
                        if (!cancelledRequestInfos.contains(requestInfo)) {
                            return;
                        }

                        boolean replaced = false;
                        for (int i = 0; i < requestInfos.size(); ++i) {
                            RequestInfo r = requestInfos.get(i);
                            if (r != null && r != requestInfo && r.offset == requestInfo.offset && r.chunkSize == requestInfo.chunkSize) {
                                FileLog.e("received cancelled chunk faster than new one! received=" + requestInfo.requestToken + " new=" + r.requestToken);
                                if (!replaced) {
                                    requestInfos.set(i, requestInfo);
                                    replaced = true;
                                } else {
                                    requestInfos.remove(i);
                                    i--;
                                }
                            }
                        }
                    }
                    for (int i = 0; i < cancelledRequestInfos.size(); ++i) {
                        RequestInfo r = cancelledRequestInfos.get(i);
                        if (r != null && r != requestInfo && r.offset == requestInfo.offset && r.chunkSize == requestInfo.chunkSize) {
                            FileLog.e("received new chunk faster than cancelled one! received=" + requestInfo.requestToken + " cancelled=" + r.requestToken);
                            cancelledRequestInfos.remove(i);
                            i--;
                        }
                    }

                    if (BuildVars.LOGS_ENABLED) {
                        FileLog.d("debug_loading: " + cacheFileFinal.getName() + " time=" + (System.currentTimeMillis() - requestInfo.requestStartTime) + " dcId=" + datacenterId + " cdn=" + isCdn + " conType=" + connectionType + " reqId" + requestInfo.requestToken);
                    }
                    if (requestInfo == priorityRequestInfo) {
                        if (BuildVars.DEBUG_VERSION) {
                            FileLog.d("frame get request completed " + priorityRequestInfo.offset);
                        }
                        priorityRequestInfo = null;
                    }
                    if (error != null) {
                        if (error.code == -2000) {
                            onNotRunningRequestCancelled(requestInfo, connectionType);
                            return;
                        } else if (!requestInfo.isCdn && FileRefController.isFileRefError(error.text)) {
                            requestReference(requestInfo);
                            return;
                        } else if (request instanceof TLMethod_upload_getCdnFile) {
                            if (error.text.equals("FILE_TOKEN_INVALID")) {
                                isCdn = false;
                                clearOperation(requestInfo, false, false);
                                startDownloadRequest(connectionType);
                                return;
                            }
                        }
                    }
                    if (response instanceof TLGen_upload_File_fileCdnRedirect) {
                        TLGen_upload_File_fileCdnRedirect res = (TLGen_upload_File_fileCdnRedirect) response;
                        if (!res.file_hashes.isEmpty()) {
                            if (cdnHashes == null) {
                                cdnHashes = new HashMap<>();
                            }
                            for (int a1 = 0; a1 < res.file_hashes.size(); a1++) {
                                TLGen_FileHash hash = res.file_hashes.get(a1);
                                cdnHashes.put(hash.offset, hash);
                            }
                        }
                        if (isPreloadVideoOperation || res.encryption_iv == null || res.encryption_key == null || res.encryption_iv.length != 16 || res.encryption_key.length != 32) {
                            error = new TLRPC.TL_error();
                            error.text = "bad redirect response";
                            error.code = 400;
                            processRequestResult(requestInfo, error);
                        } else {
                            isCdn = true;
                            cdnDatacenterId = res.dc_id;
                            cdnIv = res.encryption_iv;
                            cdnKey = res.encryption_key;
                            cdnToken = res.file_token;
                            clearOperation(requestInfo, false, false);
                            try {
                                alignRangesToCdnParts();
                            } catch (IOException e) {
                                FileLog.e(e);
                                onFail(false, 0);
                                return;
                            }
                            startDownloadRequest(connectionType);
                        }
                    } else if (response instanceof TLGen_upload_CdnFile_cdnFileReuploadNeeded) {
                        if (!reuploadingCdn) {
                            clearOperation(requestInfo, false, false);
                            TLGen_upload_CdnFile_cdnFileReuploadNeeded res = (TLGen_upload_CdnFile_cdnFileReuploadNeeded) response;
                            TLMethod_upload_reuploadCdnFile req = new TLMethod_upload_reuploadCdnFile();
                            req.file_token = cdnToken;
                            req.request_token = res.request_token;
                            sendCdnAuxRequest(false, req, (auxRequest, response1, error1) -> {
                                if (!finishCdnAuxRequest(auxRequest) || !isCdnAuxScopeCurrent(auxRequest)) return;
                                if (state != stateDownloading) {
                                    return;
                                }
                                if (response1 instanceof Vector) {
                                    final Vector<TLGen_FileHash> vector = (Vector) response1;
                                    if (!vector.objects.isEmpty()) {
                                        if (cdnHashes == null) {
                                            cdnHashes = new HashMap<>();
                                        }
                                        for (int a1 = 0; a1 < vector.objects.size(); a1++) {
                                            final TLGen_FileHash hash = vector.objects.get(a1);
                                            cdnHashes.put(hash.offset, hash);
                                        }
                                    }
                                    startDownloadRequest(connectionType);
                                } else if (error1 != null) {
                                    if (error1.text.equals("FILE_TOKEN_INVALID") || error1.text.equals("REQUEST_TOKEN_INVALID")) {
                                        isCdn = false;
                                        clearOperation(requestInfo, false, false);
                                        startDownloadRequest(connectionType);
                                    } else {
                                        onFail(false, 0);
                                    }
                                }
                            });
                        }
                    } else {
                        if (response instanceof TLGen_upload_File_file) {
                            requestInfo.response = (TLGen_upload_File_file) response;
                        } else if (response instanceof TLGen_upload_WebFile) {
                            requestInfo.responseWeb = (TLGen_upload_WebFile) response;
                            if (totalBytesCount == 0 && requestInfo.responseWeb.size != 0) {
                                totalBytesCount = requestInfo.responseWeb.size;
                            }
                        } else {
                            requestInfo.responseCdn = (TLGen_upload_CdnFile_cdnFile) response;
                        }
                        if (response != null) {
                            if (currentType == ConnectionsManager.FileTypeAudio) {
                                StatsController.getInstance(currentAccount).incrementReceivedBytesCount(response.networkType, StatsController.TYPE_AUDIOS, response.getObjectSize() + 4);
                            } else if (currentType == ConnectionsManager.FileTypeVideo) {
                                StatsController.getInstance(currentAccount).incrementReceivedBytesCount(response.networkType, StatsController.TYPE_VIDEOS, response.getObjectSize() + 4);
                            } else if (currentType == ConnectionsManager.FileTypePhoto) {
                                StatsController.getInstance(currentAccount).incrementReceivedBytesCount(response.networkType, StatsController.TYPE_PHOTOS, response.getObjectSize() + 4);
                            } else if (currentType == ConnectionsManager.FileTypeFile) {
                                if (ext != null && (ext.toLowerCase().endsWith("mp3") || ext.toLowerCase().endsWith("m4a"))) {
                                    StatsController.getInstance(currentAccount).incrementReceivedBytesCount(response.networkType, StatsController.TYPE_MUSIC, response.getObjectSize() + 4);
                                } else {
                                    StatsController.getInstance(currentAccount).incrementReceivedBytesCount(response.networkType, StatsController.TYPE_FILES, response.getObjectSize() + 4);
                                }
                            }
                        }
                        if (error == null && response != null) {
                            measureSpeed(response.getObjectSize());
                        }
                        processRequestResult(requestInfo, error);
                    }
                } finally {
                    if (requestInfo.whenCancelled != null) {
                        requestInfo.whenCancelled.run();
                    }
                }
            }, null, null, flags, datacenterId, connectionType, isLast);
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("debug_loading: " + cacheFileFinal.getName() + " dc=" + datacenterId + " send reqId " + requestInfo.requestToken + " offset=" + requestInfo.offset + " conType=" + connectionType + " priority=" + priority);
            }
            AndroidUtilities.runOnUIThread(() -> uiRequestTokens.add(requestToken));
            requestsCount++;
            if (downloadRequestPacer != null) {
                long now = SystemClock.uptimeMillis();
                downloadRequestPacer.onRequestSent(now);
                Utilities.stageQueue.postRunnable(pacedDownloadRequest, downloadRequestPacer.remainingDelay(now));
            }
        }
    }

    private boolean refreshAdaptiveDownloadWindow() {
        if (currentDownloadChunkSize == 0
                || state != stateDownloading
                || forceSmallChunk
                || isStream
                || isPreloadVideoOperation
                || transportRecoverySuccessesRemaining > 0
                || transportSafeWindowLocked
                || priorityRequestInfo != null) {
            return false;
        }

        updateParams();
        boolean bigChunk = totalBytesCount >= bigFileSizeFrom;
        int targetChunkSize = isStory
                ? downloadChunkSizeBig
                : bigChunk ? downloadChunkSizeBig : downloadChunkSize;
        int targetMaxRequests = bigChunk || isStory
                ? maxDownloadRequestsBig
                : maxDownloadRequests;
        targetMaxRequests = requestLimit(targetChunkSize, targetMaxRequests);
        if (currentDownloadChunkSize == targetChunkSize
                && currentMaxDownloadRequests == targetMaxRequests) {
            return false;
        }

        boolean deferRestart = !requestInfos.isEmpty() || !delayedRequestInfos.isEmpty();
        if (deferRestart) {
            clearOperation(null, false, false);
        }
        currentDownloadChunkSize = targetChunkSize;
        currentMaxDownloadRequests = targetMaxRequests;
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("download window updated chunk=" + currentDownloadChunkSize
                    + " requests=" + currentMaxDownloadRequests
                    + " bypass=" + wsBypassDownloadProfile);
        }
        if (deferRestart) {
            if (!postDownloadRestart()) onFail(false, 0);
            return true;
        }
        return false;
    }

    public void setDelegate(FileLoadOperationDelegate delegate) {
        this.delegate = delegate;
    }

    public static long floorDiv(long x, long y) {
        long r = x / y;
        if ((x ^ y) < 0 && (r * y != x)) {
            r--;
        }
        return r;
    }

    public boolean isFinished() {
        return state == stateFinished;
    }

    boolean isPublishedStreamFile(File path) {
        return localFilePublished && state == stateFinished && path != null && path.equals(cacheFileFinal);
    }

    private long speedStartTime, speedLastTime, speedBytes;
    private int speedChunks;

    private void measureSpeed(int bytes) {
        long now = SystemClock.elapsedRealtime();
        if (speedStartTime == 0 || now - speedLastTime > 2000) {
            speedStartTime = now;
            speedBytes = 0;
            speedChunks = 0;
        } else {
            speedBytes += bytes;
            speedChunks++;
            if (speedChunks >= 2 && speedBytes >= 128 * 1024 && now - speedStartTime >= 500) {
                DownloadSpeedEstimator.onSample(speedBytes * 8, now - speedStartTime);
                speedStartTime = now;
                speedBytes = 0;
                speedChunks = 0;
            }
        }
        speedLastTime = now;
    }

    public boolean hasStoryStartData() {
        if (state == stateFinished) {
            return true;
        }
        return isVideoDocument && downloadedBytes >= (preloadPrefixSize > 0 ? preloadPrefixSize : 1024 * 1024);
    }
}
