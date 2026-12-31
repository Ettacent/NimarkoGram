/* Modifications Copyright (C) 2026 Ettacent */
/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.SharedPreferences;
import android.util.Log;
import android.util.SparseArray;
import android.util.SparseIntArray;

import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;

import java.io.File;
import java.io.FileDescriptor;
import java.io.RandomAccessFile;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;

public class FileUploadOperation {

    private static class UploadCachedResult {
        private long bytesOffset;
        private byte[] iv;
    }

    private final int currentAccount;
    private final FileLoader.TransferOwner transferOwner;
    private final long uploadOwnerId;
    private final int uploadLoginTime;
    private boolean isLastPart;
    private boolean nextPartFirst;
    private int operationGuid;
    private static final int minUploadChunkSize = 128;
    private static final int minUploadChunkSizeBoost = 512;
    private static final int minUploadChunkSizeBig = 512;
    private static final int minUploadChunkSlowNetworkSize = 32;
    private static final int initialRequestsCount = 8;
    private static final int initialRequestsSlowNetworkCount = 1;
    private static final int maxUploadingKBytes = 1024 * 8;
    private static final int maxUploadingSlowNetworkKBytes = 32;

    private static final int MAX_PART_BYTES = 512 * 1024;
    private int maxRequestsCount;
    private int maxUploadParts;
    private int uploadConnectionsCount = 4;
    private final int[] uploadRequestsPerConnection = new int[ConnectionsManager.UploadConnectionsCountPremium];
    private int uploadChunkSize = 64 * 1024;
    private boolean slowNetwork;
    private ArrayList<byte[]> freeRequestIvs;
    private int requestNum;
    private String uploadingFilePath;
    private volatile int state;
    private final Object uploadLock = new Object();
    private boolean sourceFileLocked;
    private byte[] readBuffer;
    private FileUploadOperationDelegate delegate;
    public final SparseIntArray requestTokens = new SparseIntArray();
    public final ArrayList<Integer> uiRequestTokens = new ArrayList<>();
    private int currentPartNum;
    private long currentFileId;
    private long totalFileSize;
    private int totalPartsCount;
    private long readBytesCount;
    private long uploadedBytesCount;
    private int saveInfoTimes;
    private byte[] key;
    private byte[] iv;
    private byte[] ivChange;
    private boolean isEncrypted;
    private int fingerprint;
    private boolean isBigFile;
    private boolean forceSmallFile;
    private String fileKey;
    private long estimatedSize;
    private int uploadStartTime;
    private RandomAccessFile stream;
    private boolean started;
    private int currentUploadRequetsCount;
    private SharedPreferences preferences;
    private int currentType;
    private int lastSavedPartNum;
    private long availableSize;
    private boolean uploadFirstPartLater;
    private SparseArray<UploadCachedResult> cachedResults = new SparseArray<>();
    private boolean[] recalculatedEstimatedSize = {false, false};
    protected long lastProgressUpdateTime;

    public volatile boolean caughtPremiumFloodWait;
    public boolean premiumFloodWaitForced;

    public interface FileUploadOperationDelegate {
        void didFinishUploadingFile(FileUploadOperation operation, TLGen_InputFile inputFile, TLGen_InputEncryptedFile inputEncryptedFile, byte[] key, byte[] iv);
        void didFailedUploadingFile(FileUploadOperation operation);
        void didChangedUploadProgress(FileUploadOperation operation, long uploadedSize, long totalSize);
    }

    public FileUploadOperation(int instance, String location, boolean encrypted, long estimated, int type) {
        this(instance, location, encrypted, estimated, type, FileLoader.captureTransferOwner(instance));
    }

    FileUploadOperation(int instance, String location, boolean encrypted, long estimated, int type, FileLoader.TransferOwner owner) {
        currentAccount = instance;
        transferOwner = owner;
        uploadOwnerId = owner.userId;
        uploadLoginTime = owner.loginTime;
        uploadingFilePath = location;
        isEncrypted = encrypted;
        estimatedSize = estimated;
        currentType = type;
        uploadFirstPartLater = estimated != 0 && !isEncrypted;
    }

    public long getTotalFileSize() {
        return totalFileSize;
    }

    public long getKnownSize() {
        return Math.max(totalFileSize, estimatedSize);
    }

    FileLoader.TransferOwner getTransferOwner() {
        return transferOwner;
    }

    String getUploadingFilePath() {
        return uploadingFilePath;
    }

    boolean isEncrypted() {
        return isEncrypted;
    }

    boolean isPending() {
        return state <= 1;
    }

    public void setDelegate(FileUploadOperationDelegate fileUploadOperationDelegate) {
        delegate = fileUploadOperationDelegate;
    }

    public void start() {
        if (!transferOwner.isCurrent()) {
            cancelIfPending();
            return;
        }
        synchronized (uploadLock) {
            if (state != 0) {
                return;
            }
            state = 1;
            retainSourceFile();
        }
        if (!postStageTask(() -> {
            if (state != 1) return;
            preferences = ApplicationLoader.applicationContext.getSharedPreferences("uploadinfo", Activity.MODE_PRIVATE);
            slowNetwork = useSlowNetwork(ApplicationLoader.isConnectionSlow());
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("start upload on slow network = " + slowNetwork);
            }
            for (int a = 0, count = (slowNetwork ? initialRequestsSlowNetworkCount : initialRequestsCount); a < count; a++) {
                startUploadRequest();
            }
            startUploadRequests();
        })) {
            failUpload();
        }
    }

    void retainSourceFile() {
        synchronized (uploadLock) {
            if (state <= 1 && transferOwner.isCurrent() && !sourceFileLocked) {
                AutoDeleteMediaTask.lockFile(uploadingFilePath, this);
                sourceFileLocked = true;
            }
        }
    }

    private boolean postStageTask(Runnable task) {
        try {
            return Utilities.stageQueue.postRunnable(() -> runWithUploadLock(task));
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    private void runWithUploadLock(Runnable task) {
        synchronized (uploadLock) {
            try {
                if (!transferOwner.isCurrent() && state <= 1) {
                    cancelIfPending();
                    return;
                }
                task.run();
            } catch (Exception e) {
                FileLog.e(e);
                failUpload();
            }
        }
    }

    private void failUpload() {
        synchronized (uploadLock) {
            if (state > 1) return;
            state = 4;
            operationGuid++;
            try {
                cancelRequests();
            } catch (RuntimeException e) {
                FileLog.e(e);
            } finally {
                cleanup();
            }
        }
        if (delegate != null) delegate.didFailedUploadingFile(this);
    }

    private void startUploadRequests() {
        while (state == 1 && currentUploadRequetsCount < maxRequestsCount) {
            int count = currentUploadRequetsCount;
            startUploadRequest();
            if (currentUploadRequetsCount == count) {
                break;
            }
        }
    }

    private static boolean useSlowNetwork(boolean slow) {
        return slow && !app.nimarkogram.messenger.AppConfig.uploadSpeedBoost
                || app.nimarkogram.messenger.AppConfig.slowNetworkMode;
    }

    private void restartUpload() {
        operationGuid++;
        cancelRequests();
        AndroidUtilities.runOnUIThread(uiRequestTokens::clear);
        cleanup(false);
        isLastPart = false;
        nextPartFirst = false;
        requestNum = 0;
        currentPartNum = 0;
        readBytesCount = 0;
        uploadedBytesCount = 0;
        saveInfoTimes = 0;
        key = null;
        iv = null;
        ivChange = null;
        currentUploadRequetsCount = 0;
        Arrays.fill(uploadRequestsPerConnection, 0);
        lastSavedPartNum = 0;
        uploadFirstPartLater = estimatedSize != 0 && !isEncrypted;
        cachedResults.clear();

        for (int a = 0, count = (slowNetwork ? initialRequestsSlowNetworkCount : initialRequestsCount); a < count; a++) {
            startUploadRequest();
        }
    }

    protected void onNetworkChanged(final boolean slow) {
        if (state != 1) {
            return;
        }
        if (!postStageTask(() -> {
            if (state != 1) return;
            final boolean nextSlow = useSlowNetwork(slow);
            if (slowNetwork != nextSlow) {
                slowNetwork = nextSlow;
                if (BuildVars.LOGS_ENABLED) {
                    FileLog.d("network changed to slow = " + slowNetwork);
                }
                restartUpload();
            }
        })) {
            failUpload();
        }
    }

    public void cancel() {
        cancelIfPending();
    }

    boolean cancelIfPending() {
        synchronized (uploadLock) {
            if (state > 1) return false;
            state = 2;
            operationGuid++;
            try {
                cancelRequests();
            } catch (RuntimeException e) {
                FileLog.e(e);
            }
        }
        final Runnable cancel = () -> {
            synchronized (uploadLock) {
                cleanup();
            }
            if (delegate != null) delegate.didFailedUploadingFile(this);
        };
        if (!postStageTask(cancel)) cancel.run();
        return true;
    }

    private void cleanup() {
        cleanup(true);
    }

    private void cancelRequests() {
        try {
            for (int a = 0; a < requestTokens.size(); a++) {
                int token = requestTokens.valueAt(a);
                if (token != 0) ConnectionsManager.native_cancelRequest(currentAccount, token, true);
            }
        } finally {
            requestTokens.clear();
        }
    }

    private void cleanup(boolean releaseSourceFile) {
        try {
            if (fileKey != null) {
                if (preferences == null) {
                    preferences = ApplicationLoader.applicationContext.getSharedPreferences("uploadinfo", Activity.MODE_PRIVATE);
                }
                preferences.edit().remove(fileKey + "_time").
                        remove(fileKey + "_size").
                        remove(fileKey + "_part_size").
                        remove(fileKey + "_uploaded").
                        remove(fileKey + "_id").
                        remove(fileKey + "_iv").
                        remove(fileKey + "_key").
                        remove(fileKey + "_ivc").commit();
            }
        } catch (Exception e) {
            FileLog.e(e);
        } finally {
            try {
                if (stream != null) stream.close();
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                stream = null;
                if (releaseSourceFile && sourceFileLocked) {
                    sourceFileLocked = false;
                    AutoDeleteMediaTask.unlockFile(uploadingFilePath, this);
                }
            }
        }
    }

    protected void checkNewDataAvailable(final long newAvailableSize, final long finalSize, final Float progress) {
        if (!postStageTask(() -> {
            if (state > 1) return;
            if (progress != null && progress > 0 && progress <= 1 && newAvailableSize > 0
                    && estimatedSize != 0 && finalSize == 0) {
                boolean needRecalculation = false;
                if (progress > 0.75f && !recalculatedEstimatedSize[0]) {
                    recalculatedEstimatedSize[0] = true;
                    needRecalculation = true;
                }
                if (progress > 0.95f && !recalculatedEstimatedSize[1]) {
                    recalculatedEstimatedSize[1] = true;
                    needRecalculation = true;
                }
                if (needRecalculation) {
                    estimatedSize = (long) (newAvailableSize / (double) progress);
                }
            }

            if (estimatedSize != 0 && finalSize != 0) {
                final long fileSize;
                try {
                    fileSize = stream == null ? new File(uploadingFilePath).length() : stream.length();
                } catch (java.io.IOException e) {
                    failUpload();
                    return;
                }
                if (finalSize < 0 || fileSize != finalSize) {
                    failUpload();
                    return;
                }
                estimatedSize = 0;
                totalFileSize = finalSize;
                if (stream == null) {
                    uploadFirstPartLater = false;
                } else if (requiresFinalRestart(finalSize)) {
                        restartUpload();
                    return;
                } else {
                    calcTotalPartsCount();
                    if (uploadFirstPartLater && currentPartNum == totalPartsCount) {
                        uploadFirstPartLater = false;
                        nextPartFirst = true;
                    } else if (!uploadFirstPartLater && started) {
                        storeFileUploadInfo();
                    }
                }
            }
            availableSize = finalSize > 0 ? finalSize : newAvailableSize;
            if (currentUploadRequetsCount < maxRequestsCount) {
                startUploadRequest();
            }
        })) {
            failUpload();
        }
    }

    private void storeFileUploadInfo() {
        SharedPreferences.Editor editor = preferences.edit();
        editor.putInt(fileKey + "_time", uploadStartTime);
        editor.putLong(fileKey + "_size", totalFileSize);
        editor.putInt(fileKey + "_part_size", uploadChunkSize);
        editor.putLong(fileKey + "_id", currentFileId);
        editor.remove(fileKey + "_uploaded");
        if (isEncrypted) {
            editor.putString(fileKey + "_iv", Utilities.bytesToHex(iv));
            editor.putString(fileKey + "_ivc", Utilities.bytesToHex(ivChange));
            editor.putString(fileKey + "_key", Utilities.bytesToHex(key));
        }
        editor.commit();
    }

    private boolean requiresFinalRestart(long size) {
        if (isBigFile != (!forceSmallFile && size > 10L * 1024 * 1024)) return true;
        if (isEncrypted && size <= readBytesCount) return true;
        if (uploadFirstPartLater && currentPartNum > 1 && size < readBytesCount) return true;
        long first = uploadFirstPartLater && !isBigFile ? 1024 : uploadChunkSize;
        return size > first + (long) (maxUploadParts - 1) * uploadChunkSize;
    }

    private static int partSizeBytes(long size, int limit, int minimumKiB, boolean estimate) {
        if (size <= 0 || limit <= 0) {
            throw new IllegalArgumentException("Invalid upload size or part limit");
        }
        final long required = 1L + (size - 1L) / limit;
        if (!estimate && required > MAX_PART_BYTES) {
            throw new IllegalArgumentException("Upload exceeds the file part limit");
        }
        int bytes = minimumKiB * 1024;
        while (bytes < required && bytes < MAX_PART_BYTES) {
            bytes *= 2;
        }
        return bytes;
    }

    private void calcTotalPartsCount() {
        if (estimatedSize != 0) {
            totalPartsCount = -1;
            return;
        }
        if (totalFileSize <= 0 || totalFileSize > (long) uploadChunkSize * maxUploadParts) {
            throw new IllegalArgumentException("Invalid total upload size");
        }
        final long first = uploadFirstPartLater && !isBigFile ? 1024 : uploadChunkSize;
        final long remaining = Math.max(0, totalFileSize - first);
        final long parts = 1 + (remaining + uploadChunkSize - 1) / uploadChunkSize;
        if (parts > maxUploadParts || currentPartNum > parts) {
            throw new IllegalArgumentException("Invalid upload part count");
        }
        totalPartsCount = (int) parts;
    }

    public void setForceSmallFile() {
        forceSmallFile = true;
    }

    private void startUploadRequest() {
        runWithUploadLock(this::startUploadRequestInternal);
    }

    private void startUploadRequestInternal() {
        if (state != 1 || !transferOwner.isCurrent()) {
            if (state == 1) cancelIfPending();
            return;
        }

        final TLMethod<?> finalRequest;
        final int currentRequestPartNum;

        final int currentRequestBytes;
        final byte[] currentRequestIv;
        try {
            started = true;
            if (stream == null) {
                File cacheFile = new File(uploadingFilePath);
                stream = new RandomAccessFile(cacheFile, "r");
                boolean isInternalFile = false;
                try {
                    @SuppressLint("DiscouragedPrivateApi") Method getInt = FileDescriptor.class.getDeclaredMethod("getInt$");
                    int fdint = (Integer) getInt.invoke(stream.getFD());
                    if (AndroidUtilities.isInternalUri(fdint)) {
                        isInternalFile = true;
                    }
                } catch (Throwable e) {
                    FileLog.e(e);
                }
                if (isInternalFile) {
                    throw new Exception("trying to upload internal file");
                }
                if (estimatedSize != 0) {
                    totalFileSize = estimatedSize;
                } else {
                    totalFileSize = cacheFile.length();
                }
                isBigFile = !forceSmallFile && totalFileSize > 10 * 1024 * 1024;

                final boolean premium = AccountInstance.getInstance(currentAccount).getUserConfig().isPremium();
                final int standardLimit = MessagesController.getInstance(currentAccount).config.uploadMaxFileParts.get();
                maxUploadParts = premium ? MessagesController.getInstance(currentAccount).config.uploadMaxFilePartsPremium.get() : standardLimit;
                final int sizingLimit = totalFileSize > FileLoader.DEFAULT_MAX_FILE_SIZE ? maxUploadParts : standardLimit;
                final int minimumKiB = slowNetwork ? minUploadChunkSlowNetworkSize : isBigFile ? minUploadChunkSizeBig
                        : app.nimarkogram.messenger.AppConfig.uploadSpeedBoost ? minUploadChunkSizeBoost : minUploadChunkSize;
                uploadChunkSize = partSizeBytes(totalFileSize, sizingLimit, minimumKiB, estimatedSize != 0);
                calcTotalPartsCount();
                maxRequestsCount = Math.max(1, (slowNetwork ? maxUploadingSlowNetworkKBytes : maxUploadingKBytes) * 1024 / uploadChunkSize);
                uploadConnectionsCount = premium ? ConnectionsManager.UploadConnectionsCountPremium : 4;

                if (isEncrypted) {
                    freeRequestIvs = new ArrayList<>(maxRequestsCount);
                    for (int a = 0; a < maxRequestsCount; a++) {
                        freeRequestIvs.add(new byte[32]);
                    }
                }

                readBuffer = new byte[uploadChunkSize];

                fileKey = Utilities.MD5(currentAccount + ":" + uploadOwnerId + ":" + uploadLoginTime
                        + ":" + (isEncrypted ? "1:" : "0:") + uploadingFilePath);
                long fileSize = preferences.getLong(fileKey + "_size", 0);
                uploadStartTime = (int)(System.currentTimeMillis() / 1000);
                boolean rewrite = false;
                if (!uploadFirstPartLater && !nextPartFirst && estimatedSize == 0 && fileSize == totalFileSize
                        && preferences.getInt(fileKey + "_part_size", 0) == uploadChunkSize) {
                    currentFileId = preferences.getLong(fileKey + "_id", 0);
                    int date = preferences.getInt(fileKey + "_time", 0);
                    long uploadedSize = preferences.getLong(fileKey + "_uploaded", 0);
                    if (isEncrypted) {
                        String ivString = preferences.getString(fileKey + "_iv", null);
                        String keyString = preferences.getString(fileKey + "_key", null);
                        if (ivString != null && keyString != null) {
                            key = Utilities.hexToBytes(keyString);
                            iv = Utilities.hexToBytes(ivString);
                            if (key != null && iv != null && key.length == 32 && iv.length == 32) {
                                ivChange = new byte[32];
                                System.arraycopy(iv, 0, ivChange, 0, 32);
                            } else {
                                rewrite = true;
                            }
                        } else {
                            rewrite = true;
                        }
                    }
                    if (!rewrite && date != 0) {
                        if (isBigFile && date < uploadStartTime - 60 * 60 * 24) {
                            date = 0;
                        } else if (!isBigFile && date < uploadStartTime - 60 * 60 * 1.5f) {
                            date = 0;
                        }
                        if (date != 0) {
                            if (uploadedSize > 0 && uploadedSize < totalFileSize && uploadedSize % uploadChunkSize == 0) {
                                readBytesCount = uploadedSize;
                                currentPartNum = (int) (uploadedSize / uploadChunkSize);
                                if (!isBigFile) {
                                    for (int b = 0; b < readBytesCount / uploadChunkSize; b++) {
                                        int bytesRead = stream.read(readBuffer);
                                        int toAdd = 0;
                                        if (isEncrypted && bytesRead % 16 != 0) {
                                            toAdd += 16 - bytesRead % 16;
                                        }
                                        NativeByteBuffer sendBuffer = new NativeByteBuffer(bytesRead + toAdd);
                                        if (bytesRead != uploadChunkSize || totalPartsCount == currentPartNum + 1) {
                                            isLastPart = true;
                                        }
                                        sendBuffer.writeBytes(readBuffer, 0, bytesRead);
                                        if (isEncrypted) {
                                            for (int a = 0; a < toAdd; a++) {
                                                sendBuffer.writeByte(0);
                                            }
                                            Utilities.aesIgeEncryption(sendBuffer.buffer, key, ivChange, true, true, 0, bytesRead + toAdd);
                                        }
                                        sendBuffer.reuse();
                                    }
                                } else {
                                    stream.seek(uploadedSize);
                                    if (isEncrypted) {
                                        String ivcString = preferences.getString(fileKey + "_ivc", null);
                                        if (ivcString != null) {
                                            ivChange = Utilities.hexToBytes(ivcString);
                                            if (ivChange == null || ivChange.length != 32) {
                                                rewrite = true;
                                                readBytesCount = 0;
                                                currentPartNum = 0;
                                            }
                                        } else {
                                            rewrite = true;
                                            readBytesCount = 0;
                                            currentPartNum = 0;
                                        }
                                    }
                                }
                            } else {
                                rewrite = true;
                            }
                        }
                    } else {
                        rewrite = true;
                    }
                } else {
                    rewrite = true;
                }
                if (rewrite) {
                    stream.seek(0);
                    readBytesCount = 0;
                    currentPartNum = 0;
                    if (isEncrypted) {
                        iv = new byte[32];
                        key = new byte[32];
                        ivChange = new byte[32];
                        Utilities.random.nextBytes(iv);
                        Utilities.random.nextBytes(key);
                        System.arraycopy(iv, 0, ivChange, 0, 32);
                    }
                    currentFileId = Utilities.random.nextLong();
                    if (!nextPartFirst && !uploadFirstPartLater && estimatedSize == 0) {
                        storeFileUploadInfo();
                    }
                }

                if (isEncrypted) {
                    fingerprint = 0;
                    try {
                        java.security.MessageDigest md = java.security.MessageDigest.getInstance("MD5");
                        byte[] arr = new byte[64];
                        System.arraycopy(key, 0, arr, 0, 32);
                        System.arraycopy(iv, 0, arr, 32, 32);
                        byte[] digest = md.digest(arr);
                        for (int a = 0; a < 4; a++) {
                            fingerprint |= ((digest[a] ^ digest[a + 4]) & 0xFF) << (a * 8);
                        }
                    } catch (Exception e) {
                        FileLog.e(e);
                    }
                }
                uploadedBytesCount = readBytesCount;
                lastSavedPartNum = currentPartNum;

                if (uploadFirstPartLater) {
                    if (isBigFile) {
                        stream.seek(uploadChunkSize);
                        readBytesCount = uploadChunkSize;
                    } else {
                        stream.seek(1024);
                        readBytesCount = 1024;
                    }
                    currentPartNum = 1;
                }
            }

            if (currentUploadRequetsCount >= maxRequestsCount) {
                return;
            }

            if (estimatedSize != 0) {
                if (currentPartNum >= maxUploadParts || availableSize <= readBytesCount) return;
                final long ready = Math.min(availableSize, stream.length()) - readBytesCount;
                if (ready < uploadChunkSize || isEncrypted && ready == uploadChunkSize) {
                    return;
                }
            }

            if (nextPartFirst) {
                stream.seek(0);
                if (isBigFile) {
                    currentRequestBytes = stream.read(readBuffer);
                } else {
                    currentRequestBytes = stream.read(readBuffer, 0, 1024);
                }
                currentPartNum = 0;
            } else {
                if (estimatedSize == 0 && readBytesCount >= totalFileSize) return;
                currentRequestBytes = stream.read(readBuffer);
            }
            if (estimatedSize != 0 && currentRequestBytes < uploadChunkSize) {
                stream.seek(readBytesCount);
                return;
            }
            final long expectedBytes = nextPartFirst
                    ? Math.min(isBigFile ? uploadChunkSize : 1024, totalFileSize)
                    : Math.min(uploadChunkSize, totalFileSize - readBytesCount);
            if (currentRequestBytes <= 0 || estimatedSize == 0 && currentRequestBytes != expectedBytes) {
                failUpload();
                return;
            }
            int toAdd = 0;
            if (isEncrypted && currentRequestBytes % 16 != 0) {
                toAdd += 16 - currentRequestBytes % 16;
            }
            NativeByteBuffer sendBuffer = new NativeByteBuffer(currentRequestBytes + toAdd);
            if (nextPartFirst || currentRequestBytes != uploadChunkSize || estimatedSize == 0 && totalPartsCount == currentPartNum + 1) {
                if (uploadFirstPartLater) {
                    nextPartFirst = true;
                    uploadFirstPartLater = false;
                } else {
                    isLastPart = true;
                }
            }
            sendBuffer.writeBytes(readBuffer, 0, currentRequestBytes);
            if (isEncrypted) {
                for (int a = 0; a < toAdd; a++) {
                    sendBuffer.writeByte(0);
                }
                Utilities.aesIgeEncryption(sendBuffer.buffer, key, ivChange, true, true, 0, currentRequestBytes + toAdd);
                currentRequestIv = freeRequestIvs.get(0);
                System.arraycopy(ivChange, 0, currentRequestIv, 0, 32);
                freeRequestIvs.remove(0);
            } else {
                currentRequestIv = null;
            }
            if (isBigFile) {
                TLMethod_upload_saveBigFilePart req = new TLMethod_upload_saveBigFilePart();
                req.file_part = currentRequestPartNum = currentPartNum;
                req.file_id = currentFileId;
                if (estimatedSize != 0) {
                    req.file_total_parts = -1;
                } else {
                    req.file_total_parts = totalPartsCount;
                }
                req.bytes = sendBuffer;
                finalRequest = req;
            } else {
                TLMethod_upload_saveFilePart req = new TLMethod_upload_saveFilePart();
                req.file_part = currentRequestPartNum = currentPartNum;
                req.file_id = currentFileId;
                req.bytes = sendBuffer;
                finalRequest = req;
            }
            if (isLastPart && nextPartFirst) {
                nextPartFirst = false;
                currentPartNum = totalPartsCount - 1;
                stream.seek(totalFileSize);
            }
            readBytesCount += currentRequestBytes;
        } catch (Exception e) {
            FileLog.e(e);
            failUpload();
            return;
        }
        currentPartNum++;
        currentUploadRequetsCount++;
        final int requestNumFinal = requestNum++;
        final long currentRequestBytesOffset = readBytesCount;
        final int requestSize = finalRequest.getObjectSize() + 4;
        final int currentOperationGuid = operationGuid;

        int connectionType;
        if (slowNetwork) {
            connectionType = ConnectionsManager.ConnectionTypeUpload;
        } else {
            int connectionNum = requestNumFinal % uploadConnectionsCount;
            for (int a = 1; a < uploadConnectionsCount; a++) {
                int num = (requestNumFinal + a) % uploadConnectionsCount;
                if (uploadRequestsPerConnection[num] < uploadRequestsPerConnection[connectionNum]) {
                    connectionNum = num;
                }
            }
            connectionType = ConnectionsManager.ConnectionTypeUpload | (connectionNum << 16);
        }
        final int requestConnectionNum = connectionType >> 16;
        uploadRequestsPerConnection[requestConnectionNum]++;
        if (!transferOwner.isCurrent()) {
            cancelIfPending();
            return;
        }
        long time = System.currentTimeMillis();
        int[] requestToken = new int[1];
        requestToken[0] = ConnectionsManager.getInstance(currentAccount).sendRequestSync(finalRequest, (response, error) -> runWithUploadLock(() -> {
            if (state != 1 || currentOperationGuid != operationGuid) {
                return;
            }
            uploadRequestsPerConnection[requestConnectionNum]--;
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("debug_uploading: " + " response reqId " + requestToken[0] + " time" + uploadingFilePath);
            }
            int networkType = response != null ? response.networkType : ApplicationLoader.getCurrentNetworkType();
            if (currentType == ConnectionsManager.FileTypeAudio) {
                StatsController.getInstance(currentAccount).incrementSentBytesCount(networkType, StatsController.TYPE_AUDIOS, requestSize);
            } else if (currentType == ConnectionsManager.FileTypeVideo) {
                StatsController.getInstance(currentAccount).incrementSentBytesCount(networkType, StatsController.TYPE_VIDEOS, requestSize);
            } else if (currentType == ConnectionsManager.FileTypePhoto) {
                StatsController.getInstance(currentAccount).incrementSentBytesCount(networkType, StatsController.TYPE_PHOTOS, requestSize);
            } else if (currentType == ConnectionsManager.FileTypeFile) {
                if (uploadingFilePath != null && (uploadingFilePath.toLowerCase().endsWith("mp3") || uploadingFilePath.toLowerCase().endsWith("m4a"))) {
                    StatsController.getInstance(currentAccount).incrementSentBytesCount(networkType, StatsController.TYPE_MUSIC, requestSize);
                } else {
                    StatsController.getInstance(currentAccount).incrementSentBytesCount(networkType, StatsController.TYPE_FILES, requestSize);
                }
            }
            if (currentRequestIv != null) {
                freeRequestIvs.add(currentRequestIv);
            }
            requestTokens.delete(requestNumFinal);
            AndroidUtilities.runOnUIThread(() -> uiRequestTokens.remove((Integer) requestToken[0]));
            if (TLGen_Bool.boolTrue.is(response)) {
                if (state != 1) {
                    return;
                }
                uploadedBytesCount += currentRequestBytes;
                long size;
                if (estimatedSize != 0) {
                    size = Math.max(availableSize, estimatedSize);
                } else {
                    size = totalFileSize;
                }
                delegate.didChangedUploadProgress(FileUploadOperation.this, uploadedBytesCount, size);
                currentUploadRequetsCount--;
                if (isLastPart && currentUploadRequetsCount == 0 && state == 1) {
                    state = 3;
                    if (key == null) {
                        TLGen_InputFile result;
                        if (isBigFile) {
                            result = new TLGen_InputFile_inputFileBig();
                        } else {
                            result = new TLGen_InputFile_inputFile();
                            result.md5_checksum = "";
                        }
                        result.parts = currentPartNum;
                        result.id = currentFileId;
                        result.name = uploadingFilePath.substring(uploadingFilePath.lastIndexOf("/") + 1);
                        cleanup();
                        delegate.didFinishUploadingFile(FileUploadOperation.this, result, null, null, null);
                    } else {
                        TLGen_InputEncryptedFile result;
                        if (isBigFile) {
                            result = new TLGen_InputEncryptedFile_inputEncryptedFileBigUploaded();
                        } else {
                            result = new TLGen_InputEncryptedFile_inputEncryptedFileUploaded();
                            result.md5_checksum = "";
                        }
                        result.parts = currentPartNum;
                        result.id = currentFileId;
                        result.key_fingerprint = fingerprint;
                        cleanup();
                        delegate.didFinishUploadingFile(FileUploadOperation.this, null, result, key, iv);
                    }
                    if (currentType == ConnectionsManager.FileTypeAudio) {
                        StatsController.getInstance(currentAccount).incrementSentItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_AUDIOS, 1);
                    } else if (currentType == ConnectionsManager.FileTypeVideo) {
                        StatsController.getInstance(currentAccount).incrementSentItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_VIDEOS, 1);
                    } else if (currentType == ConnectionsManager.FileTypePhoto) {
                        StatsController.getInstance(currentAccount).incrementSentItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_PHOTOS, 1);
                    } else if (currentType == ConnectionsManager.FileTypeFile) {
                        if (uploadingFilePath != null && (uploadingFilePath.toLowerCase().endsWith("mp3") || uploadingFilePath.toLowerCase().endsWith("m4a"))) {
                            StatsController.getInstance(currentAccount).incrementSentItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_MUSIC, 1);
                        } else {
                            StatsController.getInstance(currentAccount).incrementSentItemsCount(ApplicationLoader.getCurrentNetworkType(), StatsController.TYPE_FILES, 1);
                        }
                    }
                } else if (currentUploadRequetsCount < maxRequestsCount) {
                    if (estimatedSize == 0 && !uploadFirstPartLater && !nextPartFirst) {
                        if (saveInfoTimes >= 4) {
                            saveInfoTimes = 0;
                        }
                        if (currentRequestPartNum == lastSavedPartNum) {
                            lastSavedPartNum++;
                            long offsetToSave = currentRequestBytesOffset;
                            byte[] ivToSave = currentRequestIv;
                            UploadCachedResult result;
                            while ((result = cachedResults.get(lastSavedPartNum)) != null) {
                                offsetToSave = result.bytesOffset;
                                ivToSave = result.iv;
                                cachedResults.remove(lastSavedPartNum);
                                lastSavedPartNum++;
                            }
                            if (isBigFile && offsetToSave % (1024 * 1024) == 0 || !isBigFile && saveInfoTimes == 0) {
                                SharedPreferences.Editor editor = preferences.edit();
                                editor.putLong(fileKey + "_uploaded", offsetToSave);
                                if (isEncrypted) {
                                    editor.putString(fileKey + "_ivc", Utilities.bytesToHex(ivToSave));
                                }
                                editor.commit();
                            }
                        } else {
                            UploadCachedResult result = new UploadCachedResult();
                            result.bytesOffset = currentRequestBytesOffset;
                            if (currentRequestIv != null) {
                                result.iv = new byte[32];
                                System.arraycopy(currentRequestIv, 0, result.iv, 0, 32);
                            }
                            cachedResults.put(currentRequestPartNum, result);
                        }
                        saveInfoTimes++;
                    }
                    startUploadRequests();
                }
            } else {
                failUpload();
            }
        }), null, () -> {
            if (!postStageTask(this::startUploadRequests)) failUpload();
        }, forceSmallFile ? ConnectionsManager.RequestFlagCanCompress : 0, ConnectionsManager.DEFAULT_DATACENTER_ID, connectionType, true);
        if (BuildVars.LOGS_ENABLED) {
            FileLog.d("debug_uploading: " + " send reqId " + requestToken[0] + " " + uploadingFilePath + " file_part=" + currentRequestPartNum + " isBig=" + isBigFile + " file_id=" + currentFileId);
        }
        requestTokens.put(requestNumFinal, requestToken[0]);
        AndroidUtilities.runOnUIThread(() -> uiRequestTokens.add(requestToken[0]));
    }
}
