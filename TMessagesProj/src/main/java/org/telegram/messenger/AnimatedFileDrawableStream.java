/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger;

import androidx.media3.exoplayer.ExoPlayer;


import org.telegram.tgnet.TLRPC;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

public class AnimatedFileDrawableStream implements FileLoadOperationStream {

    private FileLoadOperation loadOperation;
    private FileLoader.StreamRegistration streamOwner;
    private FileLoader.StreamRegistration streamRegistration;
    private CountDownLatch countDownLatch;
    private TLRPC.Document document;
    private ImageLocation location;
    private Object parentObject;
    private int currentAccount;
    private volatile boolean canceled;
    private final Object sync = new Object();
    private boolean restartLoading;
    private long cancellationGeneration;
    private long lastOffset;
    private volatile boolean waitingForLoad;
    private boolean preview;
    private boolean finishedLoadingFile;
    private String finishedFilePath;
    private int loadingPriority;
    private final int cacheType;

    private int debugCanceledCount;
    private boolean debugReportSend;

    public AnimatedFileDrawableStream(TLRPC.Document d, ImageLocation l, Object p, int a, boolean prev, int loadingPriority, int cacheType) {
        document = d;
        location = l;
        parentObject = p;
        currentAccount = a;
        preview = prev;
        this.loadingPriority = loadingPriority;
        this.cacheType = cacheType;
        streamOwner = FileLoader.getInstance(currentAccount).createStreamRegistration(this, null);
        streamRegistration = streamOwner;
        loadOperation = FileLoader.getInstance(currentAccount).loadStreamFileWithRegistration(this, document, location, parentObject, 0, preview, loadingPriority, cacheType, null, streamRegistration);
    }

    public boolean isFinishedLoadingFile() {
        return finishedLoadingFile;
    }

    public String getFinishedFilePath() {
        return finishedFilePath;
    }

    public int read(int offset, int readLength) {
        final long generation;
        synchronized (sync) {
            if (streamOwner.isReaderCancelled()) return 0;
            if (canceled) {
                debugCanceledCount++;
                if (!debugReportSend && debugCanceledCount > 200) {
                    debugReportSend = true;
                    FileLog.e(new RuntimeException("infinity stream reading!!!"));
                }
                return 0;
            }
            generation = cancellationGeneration;
        }
        if (readLength == 0) {
            return 0;
        } else {
            long availableLength = 0;
            try {
                while (availableLength == 0) {
                    final CountDownLatch wakeup = new CountDownLatch(1);
                    final boolean restart;
                    synchronized (sync) {
                        if (canceled || generation != cancellationGeneration) return 0;
                        countDownLatch = wakeup;
                        restart = restartLoading;
                    }
                    if (restart && !reacquireLoadOperation(offset, generation)) return 0;
                    final FileLoadOperation operation;
                    final FileLoader.StreamRegistration registration;
                    synchronized (sync) {
                        if (canceled || generation != cancellationGeneration) return 0;
                        operation = loadOperation;
                        registration = streamRegistration;
                    }
                    if (operation == null || registration == null) return 0;
                    if (!registration.isAttachedTo(operation)) {
                        if (registration.canRecover(operation) && reacquireLoadOperation(offset, generation)) continue;
                        return 0;
                    }
                    long[] result = operation.getDownloadedLengthFromOffset(offset, readLength);
                    if (!registration.isAttachedTo(operation)) {
                        if (registration.canRecover(operation) && reacquireLoadOperation(offset, generation)) continue;
                        return 0;
                    }
                    synchronized (sync) {
                        if (canceled || generation != cancellationGeneration || streamOwner.isReaderCancelled()) return 0;
                        availableLength = result[0];
                        if (result[2] != 0) {
                            return 0;
                        }
                        if (!finishedLoadingFile && result[1] != 0) {
                            finishedLoadingFile = true;
                            finishedFilePath = operation.getCacheFileFinal().getAbsolutePath();
                        }
                        if (availableLength == 0 && result[1] != 0) {
                            return 0;
                        }
                    }
                    if (availableLength == 0) {
                        synchronized (sync) {
                            if (canceled || generation != cancellationGeneration) return 0;
                        }
                        if (operation.isPaused() || lastOffset != offset || preview) {
                            if (!reacquireLoadOperation(offset, generation)) return 0;
                            if (operation != loadOperation) continue;
                            lastOffset = offset + availableLength;
                        }
                        synchronized (sync) {
                            if (canceled || generation != cancellationGeneration) {
                                return 0;
                            }
                            waitingForLoad = true;
                        }
                        if (!preview) {
                            FileLoader.getInstance(currentAccount).setLoadingVideo(document, false, true);
                        }
                        try {
                            wakeup.await(1, TimeUnit.SECONDS);
                        } finally {
                            synchronized (sync) {
                                if (generation == cancellationGeneration) waitingForLoad = false;
                            }
                        }
                    }
                }
                synchronized (sync) {
                    if (canceled || generation != cancellationGeneration || streamOwner.isReaderCancelled()) return 0;
                    lastOffset = offset + availableLength;
                }
            } catch (Exception e) {
                FileLog.e(e, false);
                if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            } finally {
                synchronized (sync) {
                    if (generation == cancellationGeneration) {
                        countDownLatch = null;
                        waitingForLoad = false;
                    }
                }
            }
            return (int) availableLength;
        }
    }

    private boolean reacquireLoadOperation(int offset, long generation) {
        final FileLoader.StreamRegistration registration;
        synchronized (sync) {
            if (canceled || generation != cancellationGeneration || streamOwner.isReaderCancelled()) return false;
            if (streamRegistration == null || streamRegistration.isClosed()) streamRegistration = streamOwner.fork();
            registration = streamRegistration;
        }
        FileLoadOperation replacement = FileLoader.getInstance(currentAccount).loadStreamFileWithRegistration(this, document, location, parentObject, offset, preview, loadingPriority, cacheType, () -> {
            synchronized (sync) {
                return !canceled && generation == cancellationGeneration && streamRegistration == registration;
            }
        }, registration);
        final boolean stale;
        synchronized (sync) {
            stale = canceled || generation != cancellationGeneration || streamRegistration != registration;
            if (!stale && replacement != null) {
                if (replacement != loadOperation) {
                    loadOperation = replacement;
                    finishedLoadingFile = false;
                    finishedFilePath = null;
                }
                restartLoading = false;
            }
        }
        if (stale) registration.close();
        return !stale && replacement != null;
    }

    public void cancel() {
        cancel(true);
    }

    public void cancel(boolean removeLoading) {
        final FileLoader.StreamRegistration registration;
        final Runnable cancel;
        synchronized (sync) {
            if (canceled) return;
            cancellationGeneration++;
            waitingForLoad = false;
            restartLoading = true;
            registration = streamRegistration;
            streamRegistration = null;
            if (countDownLatch != null) {
                countDownLatch.countDown();
                countDownLatch = null;
                if (removeLoading && !preview) FileLoader.getInstance(currentAccount).removeLoadingVideo(document, false, true);
            }
            if (parentObject instanceof MessageObject) {
                MessageObject messageObject = (MessageObject) parentObject;
                if (DownloadController.getInstance(messageObject.currentAccount).isDownloading(messageObject))  {
                    removeLoading = false;
                }
            }
            cancel = removeLoading && registration != null ? registration.prepareCancel() : null;
            canceled = true;
        }
        if (registration != null) registration.close();
        if (cancel != null) cancel.run();
    }

    public void reset() {
        synchronized (sync) {
            if (canceled) {
                streamOwner = streamOwner.restart();
                streamRegistration = null;
                restartLoading = true;
            }
            canceled = false;
        }
    }

    public TLRPC.Document getDocument() {
        return document;
    }

    public ImageLocation getLocation() {
        return location;
    }

    public Object getParentObject() {
        return document;
    }

    public boolean isPreview() {
        return preview;
    }

    public int getCurrentAccount() {
        return currentAccount;
    }

    public boolean isWaitingForLoad() {
        return waitingForLoad;
    }

    @Override
    public void newDataAvailable() {
        synchronized (sync) {
            if (countDownLatch != null) {
                countDownLatch.countDown();
            }
        }
    }

    public boolean isCanceled() {
        return canceled;
    }
}
