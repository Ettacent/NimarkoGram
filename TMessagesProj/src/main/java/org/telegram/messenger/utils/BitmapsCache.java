/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger.utils;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueuePoolBackground;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.Utilities;
import org.telegram.ui.Components.RLottieDrawable;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class BitmapsCache {

    public final static int FRAME_RESULT_OK = 0;
    public final static int FRAME_RESULT_NO_FRAME = -1;
    public static final int COMPRESS_QUALITY_DEFAULT = 60;
    private final Cacheable source;
    private final boolean fittedWebmSticker;
    private static boolean mkdir;
    String fileName;
    int w;
    int h;
    public final AtomicInteger framesProcessed = new AtomicInteger(0);

    ArrayList<FrameOffset> frameOffsets = new ArrayList<>();

    final boolean useSharedBuffers;
    private static final ThreadLocal<byte[]> sharedBuffer = new ThreadLocal<>();
    private static final int MAX_FRAME_COUNT = 10_000;
    private static final int HEADER_BYTES = 5;
    byte[] bufferTmp;

    private final static int N = Utilities.clamp(Runtime.getRuntime().availableProcessors() - 2, 6, 1);
    private static ThreadPoolExecutor bitmapCompressExecutor;
    private final Object mutex = new Object();
    private int frameIndex;
    boolean error;
    volatile boolean fileExist;
    int compressQuality;

    final File file;

    private int tryCount;

    public AtomicBoolean cancelled = new AtomicBoolean(false);

    public BitmapsCache(File sourceFile, Cacheable source, CacheOptions options, int w, int h, boolean noLimit) {
        this(sourceFile, source, options, w, h, noLimit, 0);
    }

    public BitmapsCache(File sourceFile, Cacheable source, CacheOptions options, int w, int h, boolean noLimit, int fitz) {
        this(sourceFile, source, options, w, h, noLimit, fitz, false);
    }

    public BitmapsCache(File sourceFile, Cacheable source, CacheOptions options, int w, int h, boolean noLimit, boolean fittedWebmSticker) {
        this(sourceFile, source, options, w, h, noLimit, 0, fittedWebmSticker);
    }

    private BitmapsCache(File sourceFile, Cacheable source, CacheOptions options, int w, int h, boolean noLimit, int fitz, boolean fittedWebmSticker) {
        this.source = source;
        this.fittedWebmSticker = fittedWebmSticker;
        this.w = w;
        this.h = h;
        compressQuality = options.compressQuality;
        fileName = sourceFile.getName();
        if (bitmapCompressExecutor == null) {
            bitmapCompressExecutor = new ThreadPoolExecutor(N, N, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
        }

        File fileTmo = new File(FileLoader.checkDirectory(FileLoader.MEDIA_DIR_CACHE), "acache");
        if (!mkdir) {
            fileTmo.mkdir();
            mkdir = true;
        }
        file = new File(fileTmo, fileName + "_" + w + "_" + h + (noLimit ? "_nolimit" : " ")
                + (fitz != 0 ? "_fitz" + fitz : "") + (fittedWebmSticker ? "_webmfit1" : "") + ".pcache2");
        useSharedBuffers = w < AndroidUtilities.dp(60) && h < AndroidUtilities.dp(60);

        // check cache created in file load queue only for high devices
        if (SharedConfig.getDevicePerformanceClass() >= SharedConfig.PERFORMANCE_CLASS_HIGH) {
            fileExist = file.exists();
            if (fileExist) {
                RandomAccessFile randomAccessFile = null;
                try {
                    randomAccessFile = new RandomAccessFile(file, "r");
                    cacheCreated = readFrameTable(randomAccessFile, true);
                    if (cacheCreated) {
                        cachedFile = randomAccessFile;
                    } else {
                        fileExist = false;
                    }
                } catch (IOException e) {
                    cacheCreated = false;
                    fileExist = false;
                } finally {
                    try {
                        if (cachedFile != randomAccessFile && randomAccessFile != null) {
                            randomAccessFile.close();
                        }
                    } catch (IOException e) {
                        e.printStackTrace();
                    }
                }
            }
            checked = true;
        } else {
            fileExist = false;
            cacheCreated = false;
        }
    }

    public volatile boolean checked;
    volatile boolean checkCache;
    volatile boolean cacheCreated;
    volatile boolean recycled;

    RandomAccessFile cachedFile;
    BitmapFactory.Options options;

    private static int taskCounter;
    private static CacheGeneratorSharedTools sharedTools;

    public static void incrementTaskCounter() {
        taskCounter++;
    }

    public static void decrementTaskCounter() {
        taskCounter--;
        if (taskCounter <= 0) {
            taskCounter = 0;
            RLottieDrawable.lottieCacheGenerateQueue.postRunnable(() -> {
                if (sharedTools != null) {
                    sharedTools.release();
                    sharedTools = null;
                }
            });
        }

    }

    public void createCache() {
        RandomAccessFile generationFile = null;
        final CountDownLatch[] countDownLatch = new CountDownLatch[N];
        final AtomicBoolean closed = new AtomicBoolean(false);
        try {
            if (file.exists()) {
                RandomAccessFile randomAccessFile = null;
                try {
                    randomAccessFile = new RandomAccessFile(file, "r");
                    cacheCreated = readFrameTable(randomAccessFile, true);
                    if (cacheCreated) {
                        closeCachedFile();
                        cachedFile = randomAccessFile;
                        fileExist = true;
                        checked = true;
                        return;
                    }
                    file.delete();
                } catch (Throwable e) {
                    try {
                        file.delete();
                    } catch (Throwable e2) {

                    }
                } finally {
                    if (cachedFile != randomAccessFile && randomAccessFile != null) {
                        try {
                            randomAccessFile.close();
                        } catch (Throwable e2) {

                        }
                    }
                }
            }
            cacheCreated = false;
            fileExist = false;
            RandomAccessFile randomAccessFile = new RandomAccessFile(file, "rw");
            generationFile = randomAccessFile;
            randomAccessFile.setLength(0);

            if (sharedTools == null) {
                sharedTools = new CacheGeneratorSharedTools();
            }
            sharedTools.allocate(h, w);
            Bitmap[] bitmap = sharedTools.bitmap;
            ImmutableByteArrayOutputStream[] byteArrayOutputStream = sharedTools.byteArrayOutputStream;

            ArrayList<FrameOffset> frameOffsets = new ArrayList<>();
            RandomAccessFile finalRandomAccessFile = randomAccessFile;

            finalRandomAccessFile.writeBoolean(false);
            finalRandomAccessFile.writeInt(0);

            int index = 0;
            int framePosition = 0;

            source.prepareForGenerateCache();

            while (true) {
                if (countDownLatch[index] != null) {
                    try {
                        countDownLatch[index].await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }

                if (cancelled.get() || closed.get()) {
                    if (BuildVars.DEBUG_VERSION) {
                        FileLog.d("cancelled cache generation");
                    }
                    closed.set(true);
                    return;
                }

                final Bitmap frameBitmap = bitmap[index];
                final ImmutableByteArrayOutputStream frameStream = byteArrayOutputStream[index];
                if (frameBitmap == null || frameBitmap.isRecycled() || frameStream == null) {
                    return;
                }
                int frameResult = source.getNextFrame(frameBitmap);
                if (frameResult < 0) {
                    throw new IOException("Unable to decode sticker cache frame");
                }
                if (frameResult != 1) {
                    break;
                }
                countDownLatch[index] = new CountDownLatch(1);


                int finalIndex = index;
                int finalFramePosition = framePosition;
                RandomAccessFile finalRandomAccessFile1 = randomAccessFile;
                final CountDownLatch frameCompleted = countDownLatch[finalIndex];
                try {
                    bitmapCompressExecutor.execute(() -> {
                        compressFrame(frameBitmap, frameStream,
                                finalRandomAccessFile1, finalFramePosition, frameOffsets,
                                closed, frameCompleted);
                    });
                } catch (RuntimeException | OutOfMemoryError e) {
                    closed.set(true);
                    countDownLatch[finalIndex].countDown();
                    throw e;
                }

                index++;
                framePosition++;
                if (index >= N) {
                    index = 0;
                }
                framesProcessed.set(framePosition);
            }
            for (int i = 0; i < N; i++) {
                if (countDownLatch[i] != null) {
                    try {
                        countDownLatch[i].await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
            }
            if (closed.get() || cancelled.get() || frameOffsets.isEmpty()) {
                randomAccessFile.close();
                return;
            }
            int arrayOffset = (int) randomAccessFile.length();

            Collections.sort(frameOffsets, Comparator.comparingInt(o -> o.index));
            byteArrayOutputStream[0].reset();
            int count = frameOffsets.size();
            byteArrayOutputStream[0].writeInt(count);
            for (int i = 0; i < frameOffsets.size(); i++) {
                byteArrayOutputStream[0].writeInt(frameOffsets.get(i).frameOffset);
                byteArrayOutputStream[0].writeInt(frameOffsets.get(i).frameSize);
            }
            randomAccessFile.write(byteArrayOutputStream[0].buf, 0, 4 + 4 * 2 * count);
            byteArrayOutputStream[0].reset();
            randomAccessFile.seek(1);
            randomAccessFile.writeInt(arrayOffset);
            randomAccessFile.seek(0);
            randomAccessFile.writeBoolean(true);
            closed.set(true);
            randomAccessFile.close();

            this.frameOffsets.clear();
            this.frameOffsets.addAll(frameOffsets);
            closeCachedFile();
            cachedFile = new RandomAccessFile(file, "r");
            cacheCreated = true;
            fileExist = true;
            checked = true;
        } catch (FileNotFoundException e) {
            e.printStackTrace();
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            closed.set(true);
            boolean interrupted = false;
            for (CountDownLatch task : countDownLatch) {
                if (task == null) continue;
                for (;;) {
                    try {
                        task.await();
                        break;
                    } catch (InterruptedException e) {
                        interrupted = true;
                    }
                }
            }
            if (generationFile != null) {
                try {
                    generationFile.close();
                } catch (IOException e) {
                    FileLog.e(e);
                }
            }
            source.releaseForGenerateCache();
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
    private void compressFrame(Bitmap bitmap, ImmutableByteArrayOutputStream output,
                               RandomAccessFile target, int framePosition,
                               ArrayList<FrameOffset> offsets, AtomicBoolean closed,
                               CountDownLatch completed) {
        try {
            if (cancelled.get() || closed.get()) return;
            Bitmap.CompressFormat format = Build.VERSION.SDK_INT <= 28
                    ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.WEBP;
            output.reset();
            if (!bitmap.compress(format, compressQuality, output) || output.count == 0) {
                throw new IOException("Unable to encode sticker cache frame");
            }
            synchronized (mutex) {
                if (cancelled.get() || closed.get()) return;
                FrameOffset offset = new FrameOffset(framePosition);
                offset.frameOffset = (int) target.length();
                target.write(output.buf, 0, output.count);
                offset.frameSize = output.count;
                offsets.add(offset);
            }
        } catch (Exception | OutOfMemoryError e) {
            closed.set(true);
            FileLog.e(e);
        } finally {
            output.reset();
            completed.countDown();
        }
    }

    private boolean readFrameTable(RandomAccessFile input, boolean load) throws IOException {
        final long length = input.length();
        if (length < HEADER_BYTES || !input.readBoolean()) {
            return false;
        }
        final int offset = input.readInt();
        if (offset <= HEADER_BYTES || offset > length - 4) {
            return false;
        }
        input.seek(offset);
        final int count = input.readInt();
        if (count <= 0 || count > MAX_FRAME_COUNT || (long) offset + 4 + 8L * count > length) {
            return false;
        }
        byte[] bytes = new byte[count * 8];
        input.readFully(bytes);
        ByteBuffer table = ByteBuffer.wrap(bytes);
        ArrayList<FrameOffset> frames = load ? new ArrayList<>(count) : null;
        final long maxEncodedSize = 8L * w * h + 65536L;
        for (int i = 0; i < count; i++) {
            int start = table.getInt();
            int size = table.getInt();
            if (start < HEADER_BYTES || size <= 0 || size > offset - start || size > maxEncodedSize) {
                return false;
            }
            if (load) {
                FrameOffset frame = new FrameOffset(i);
                frame.frameOffset = start;
                frame.frameSize = size;
                frames.add(frame);
            }
        }
        if (load) {
            frameOffsets = frames;
        }
        return true;
    }

    public void cancelCreate() {
//        cancelled.set(true);
    }

    public int getFrame(Bitmap bitmap, Metadata metadata) {
        int res = getFrame(frameIndex, bitmap);
        metadata.frame = frameIndex;
        if (cacheCreated && !frameOffsets.isEmpty()) {
            frameIndex++;
            if (frameIndex >= frameOffsets.size()) {
                frameIndex = 0;
            }
        }
        return res;
    }

    public boolean cacheExist() {
        if (checkCache) {
            return cacheCreated;
        }
        synchronized (mutex) {
            try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
                cacheCreated = readFrameTable(input, false);
            } catch (IOException e) {
                cacheCreated = false;
            }
            fileExist = cacheCreated;
            checkCache = true;
            checked = true;
            return cacheCreated;
        }
    }

    private Bitmap tmpRgbaBitmap;

    public int getFrame(int index, Bitmap bitmap) {
        if (error) {
            return FRAME_RESULT_NO_FRAME;
        }
        RandomAccessFile randomAccessFile = null;
        try {
            FrameOffset selectedFrame;
            if (!cacheCreated && !fileExist) {
                return FRAME_RESULT_NO_FRAME;
            }
            byte[] bufferTmp;
            if (!cacheCreated || cachedFile == null) {
                randomAccessFile = new RandomAccessFile(file, "r");
                cacheCreated = readFrameTable(randomAccessFile, true);
                if (!cacheCreated) {
                    fileExist = false;
                    checked = true;
                    return FRAME_RESULT_NO_FRAME;
                }
            } else {
                randomAccessFile = cachedFile;
            }
            if (frameOffsets.size() == 0) {
                return FRAME_RESULT_NO_FRAME;
            }
            index = Utilities.clamp(index, frameOffsets.size() - 1, 0);
            selectedFrame = frameOffsets.get(index);
            randomAccessFile.seek(selectedFrame.frameOffset);

            bufferTmp = getBuffer(selectedFrame);
            randomAccessFile.readFully(bufferTmp, 0, selectedFrame.frameSize);
            if (!recycled) {
                if (cachedFile != randomAccessFile) {
                    closeCachedFile();
                }
                cachedFile = randomAccessFile;
            } else {
                cachedFile = null;
            }

            if (options == null) {
                options = new BitmapFactory.Options();
            }

            final boolean singleChannel = bitmap.getConfig() == Bitmap.Config.ALPHA_8;
            if (singleChannel) {
                if (tmpRgbaBitmap == null || tmpRgbaBitmap.getWidth() != bitmap.getWidth() || tmpRgbaBitmap.getHeight() != bitmap.getHeight()) {
                    tmpRgbaBitmap = Bitmap.createBitmap(bitmap.getWidth(), bitmap.getHeight(), Bitmap.Config.ARGB_8888);
                }
                options.inBitmap = tmpRgbaBitmap;
            } else {
                options.inBitmap = bitmap;
            }
            Bitmap decoded = BitmapFactory.decodeByteArray(bufferTmp, 0, selectedFrame.frameSize, options);
            if (decoded == null || fittedWebmSticker && (decoded != bitmap || decoded.getWidth() != w || decoded.getHeight() != h)) {
                if (decoded != null && decoded != options.inBitmap) {
                    decoded.recycle();
                }
                error = true;
                closeCachedFile();
                return FRAME_RESULT_NO_FRAME;
            }
            if (singleChannel) {
                Utilities.extractAlpha(tmpRgbaBitmap, bitmap);
            }
            return FRAME_RESULT_OK;
        } catch (IOException e) {
            cacheCreated = false;
            fileExist = false;
            checked = true;
            closeCachedFile();
        } catch (Throwable e) {
            FileLog.e(e, false);
            if (++tryCount > 10) {
                error = true;
                closeCachedFile();
            }
        } finally {
            if (options != null) {
                options.inBitmap = null;
            }
            if (randomAccessFile != null && randomAccessFile != cachedFile) {
                try {
                    randomAccessFile.close();
                } catch (IOException e) {
                    FileLog.e(e);
                }
            }
        }
        return FRAME_RESULT_NO_FRAME;
    }

    private void closeCachedFile() {
        RandomAccessFile input = cachedFile;
        cachedFile = null;
        if (input != null) {
            try {
                input.close();
            } catch (IOException e) {
                FileLog.e(e);
            }
        }
    }

    private byte[] getBuffer(FrameOffset selectedFrame) {
        boolean useSharedBuffers = this.useSharedBuffers && Thread.currentThread().getName().startsWith(DispatchQueuePoolBackground.THREAD_PREFIX);
        byte[] bufferTmp = useSharedBuffers ? sharedBuffer.get() : this.bufferTmp;
        if (bufferTmp == null || bufferTmp.length < selectedFrame.frameSize) {
            bufferTmp = new byte[(int) (selectedFrame.frameSize * 1.3f)];
            if (useSharedBuffers) {
                sharedBuffer.set(bufferTmp);
            } else {
                this.bufferTmp = bufferTmp;
            }
        }
        return bufferTmp;
    }

    public boolean needGenCache() {
        return !cacheCreated || !fileExist;
    }

    public void recycle() {
        recycled = true;
        closeCachedFile();
    }

    public int getFrameCount() {
        return frameOffsets.size();
    }

    public boolean isCreated() {
        return cacheCreated && fileExist;
    }

    private class FrameOffset {
        final int index;
        int frameSize;
        int frameOffset;

        private FrameOffset(int index) {
            this.index = index;
        }
    }

    public interface Cacheable {
        void prepareForGenerateCache();

        int getNextFrame(Bitmap bitmap);

        void releaseForGenerateCache();
    }

    public static class Metadata {
        public int frame;
    }

    public static class CacheOptions {
        public int compressQuality = 100;
        public boolean fallback = false;
        public boolean firstFrame;
    }

    private static class CacheGeneratorSharedTools {
        ImmutableByteArrayOutputStream[] byteArrayOutputStream = new ImmutableByteArrayOutputStream[N];
        private Bitmap[] bitmap = new Bitmap[N];

        private int lastSize;

        void allocate(int h, int w) {
            int size = (w << 16) + h;
            boolean recreateBitmaps = false;
            if (lastSize != size) {
                recreateBitmaps = true;
            }
            lastSize = size;
            for (int i = 0; i < N; i++) {
                if (recreateBitmaps || bitmap[i] == null || bitmap[i].isRecycled()) {
                    if (bitmap[i] != null) {
                        Bitmap bitmapToRecycle = bitmap[i];
                        Utilities.globalQueue.postRunnable(() -> {
                            try {
                                bitmapToRecycle.recycle();
                            } catch (Exception e) {

                            }
                        });
                    }
                    bitmap[i] = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                }
                if (byteArrayOutputStream[i] == null) {
                    byteArrayOutputStream[i] = new ImmutableByteArrayOutputStream(w * h * 2);
                }
            }
        }

        void release() {
            ArrayList<Bitmap> bitmapsToRecycle = null;
            for (int i = 0; i < N; i++) {
                if (bitmap[i] != null) {
                    if (bitmapsToRecycle == null) {
                        bitmapsToRecycle = new ArrayList<>();
                    }
                    bitmapsToRecycle.add(bitmap[i]);
                }
                bitmap[i] = null;
                byteArrayOutputStream[i] = null;
            }
            if (bitmapsToRecycle != null) {
                ArrayList<Bitmap> finalBitmapsToRecycle = bitmapsToRecycle;
                Utilities.globalQueue.postRunnable(() -> {
                    for (Bitmap bitmap : finalBitmapsToRecycle) {
                        bitmap.recycle();
                    }
                });
            }
        }

    }
}
