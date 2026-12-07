/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.quotes;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Picture;
import android.os.Handler;
import android.os.Looper;
import android.system.ErrnoException;
import android.system.Os;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;
import java.util.zip.Deflater;

public final class QuoteStripEncoder {
    private static final int MAX_WIDTH = 8_192;
    private static final int MAX_HEIGHT = 32_768;
    private static final long MAX_PIXELS = 24_000_000L;
    private static final int MAX_STRIP_ROWS = 256;
    private static final int BATCH_ROWS = 16;
    private static final int MAX_STRIP_PIXELS = 1_048_576;
    private static final long PAINT_TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(5);
    private static final long CANCEL_POLL_NANOS = TimeUnit.MILLISECONDS.toNanos(25);

    private static final long PNG_SIGNATURE = 0x89504e470d0a1a0aL;
    private static final int IHDR = 0x49484452;
    private static final int IDAT = 0x49444154;
    private static final int IEND = 0x49454e44;

    private QuoteStripEncoder() {
    }

    public interface Painter {
        void paint(Canvas canvas, int top, int height) throws Exception;
    }

    static Painter singleFrame(int width, int height, Painter source) {
        return new Painter() {
            private Picture frame;

            @Override public void paint(Canvas canvas, int top, int rows) throws Exception {
                if (frame == null) {
                    Picture picture = new Picture();
                    Canvas recording = picture.beginRecording(width, height);
                    try {
                        recording.setDensity(canvas.getDensity());
                        source.paint(recording, 0, height);
                    } finally {
                        picture.endRecording();
                    }
                    frame = picture;
                }
                canvas.drawPicture(frame);
            }
        };
    }

    public interface Cancelled {
        boolean isCancelled();
    }

    public static void write(File dest, int width, int height, int stripHeight, Painter p, Cancelled c)
            throws Exception {
        Looper mainLooper = Looper.getMainLooper();
        if (Thread.currentThread() == mainLooper.getThread()) {
            throw new IllegalStateException("Quote PNG encoding requires a background thread");
        }
        Objects.requireNonNull(dest);
        Objects.requireNonNull(p);
        Objects.requireNonNull(c);
        if (width <= 0 || height <= 0 || stripHeight <= 0 || width > MAX_WIDTH
                || height > MAX_HEIGHT || (long) width * height > MAX_PIXELS) {
            throw new IllegalArgumentException("Invalid quote PNG dimensions or strip height");
        }
        checkCancelled(c);
        int stripRows = Math.min(Math.min(stripHeight, height),
                Math.min(MAX_STRIP_ROWS, MAX_STRIP_PIXELS / width));
        File target = dest.getAbsoluteFile();
        File parent = target.getParentFile();
        if (parent == null) {
            throw new IOException("Quote PNG destination needs a parent directory");
        }
        File temp = File.createTempFile(".quote-", ".tmp", parent);
        try {
            try (FileOutputStream file = new FileOutputStream(temp);
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(file))) {
                encode(output, width, height, stripRows, p, c, new Handler(mainLooper));
                output.flush();
                checkCancelled(c);
                file.getFD().sync();
            }
            checkCancelled(c);
            try {
                Os.rename(temp.getPath(), target.getPath());
            } catch (ErrnoException failure) {
                throw new IOException("Could not publish quote PNG", failure);
            }
        } catch (Throwable failure) {
            try {
                if (!temp.delete() && temp.exists()) {
                    failure.addSuppressed(new IOException("Could not remove temporary quote PNG"));
                }
            } catch (SecurityException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    static void writeBitmap(File destination, Bitmap bitmap, Cancelled cancelled) throws Exception {
        if (bitmap.hasAlpha() && isOpaque(bitmap, cancelled)) {
            bitmap.setHasAlpha(false);
        }
        checkCancelled(cancelled);
        try (BufferedOutputStream stream = new BufferedOutputStream(new FileOutputStream(destination))) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) {
                throw new IOException("Bitmap compression failed");
            }
        }
    }

    private static boolean isOpaque(Bitmap bitmap, Cancelled cancelled) throws InterruptedException {
        int width = bitmap.getWidth(), height = bitmap.getHeight();
        int[] pixels;
        try {
            pixels = new int[width * Math.min(BATCH_ROWS, height)];
        } catch (OutOfMemoryError unavailable) {
            return false;
        }
        for (int y = 0; y < height; y += BATCH_ROWS) {
            checkCancelled(cancelled);
            int rows = Math.min(BATCH_ROWS, height - y);
            bitmap.getPixels(pixels, 0, width, 0, y, width, rows);
            int sharedBits = -1;
            for (int i = 0; i < width * rows; i++) sharedBits &= pixels[i];
            if ((sharedBits >>> 24) != 255) return false;
        }
        return true;
    }

    private static void encode(DataOutputStream output, int width, int height, int stripRows,
            Painter painter, Cancelled cancelled, Handler main) throws Exception {
        CRC32 crc = new CRC32();
        byte[] header = ByteBuffer.allocate(13)
                .putInt(width).putInt(height).put((byte) 8).put((byte) 6).array();
        output.writeLong(PNG_SIGNATURE);
        writeChunk(output, crc, IHDR, header, header.length);

        int batchRows = Math.min(BATCH_ROWS, stripRows);
        int[] pixels = new int[width * batchRows];
        byte[] currentRow = new byte[4 * width];
        byte[] previousRow = new byte[currentRow.length];
        int stride = 1 + currentRow.length;
        byte[] scanlines = new byte[batchRows * stride];
        byte[] compressed = new byte[32 * 1024];
        Deflater deflater = new Deflater();
        try {
            Bitmap bitmap = Bitmap.createBitmap(width, stripRows, Bitmap.Config.ARGB_8888);
            StripPaint paint = null;
            try {
                for (int top = 0; top < height; top += stripRows) {
                    checkCancelled(cancelled);
                    int rows = Math.min(stripRows, height - top);
                    bitmap.eraseColor(Color.TRANSPARENT);
                    paint = new StripPaint(bitmap, width, top, rows, painter, cancelled);
                    if (!main.post(paint)) {
                        throw new IOException("Could not schedule quote strip paint");
                    }
                    paint.await();
                    paint = null;

                    for (int y = 0; y < rows; y += batchRows) {
                        checkCancelled(cancelled);
                        int count = Math.min(batchRows, rows - y);
                        bitmap.getPixels(pixels, 0, width, 0, y, width, count);
                        for (int row = 0; row < count; row++) {
                            int offset = 0;
                            for (int x = row * width, end = x + width; x < end; x++) {
                                int pixel = pixels[x];
                                currentRow[offset++] = (byte) (pixel >>> 16);
                                currentRow[offset++] = (byte) (pixel >>> 8);
                                currentRow[offset++] = (byte) pixel;
                                currentRow[offset++] = (byte) (pixel >>> 24);
                            }
                            filterRow(currentRow, previousRow, scanlines, row * stride);
                            byte[] swap = previousRow;
                            previousRow = currentRow;
                            currentRow = swap;
                        }
                        deflater.setInput(scanlines, 0, count * stride);
                        while (!deflater.needsInput()) {
                            writeCompressed(output, crc, deflater, compressed);
                        }
                    }
                }
            } finally {
                if (paint == null || paint.abandon(main)) {
                    bitmap.recycle();
                }
            }

            deflater.finish();
            while (!deflater.finished()) {
                checkCancelled(cancelled);
                writeCompressed(output, crc, deflater, compressed);
            }
            writeChunk(output, crc, IEND, compressed, 0);
        } finally {
            deflater.end();
        }
    }

    private static void filterRow(byte[] row, byte[] previous, byte[] output, int start) {
        if (java.util.Arrays.equals(row, previous)) {
            output[start] = 2;
            java.util.Arrays.fill(output, start + 1, start + 1 + row.length, (byte) 0);
            return;
        }
        int none = 0, sub = 0, up = 0, average = 0, paeth = 0;
        for (int i = 0; i < row.length; i++) {
            int raw = row[i] & 255;
            int left = i < 4 ? 0 : row[i - 4] & 255;
            int above = previous[i] & 255;
            int diagonal = i < 4 ? 0 : previous[i - 4] & 255;
            none += Math.abs(row[i]);
            if (raw == left && raw == above && raw == diagonal) continue;
            sub += Math.abs((byte) (raw - left));
            up += Math.abs((byte) (raw - above));
            average += Math.abs((byte) (raw - ((left + above) >>> 1)));
            paeth += Math.abs((byte) (raw - paeth(left, above, diagonal)));
        }
        int kind = 0, best = none;
        if (sub < best) { kind = 1; best = sub; }
        if (up < best) { kind = 2; best = up; }
        if (average < best) { kind = 3; best = average; }
        if (paeth < best) kind = 4;
        output[start] = (byte) kind;
        if (kind == 0) {
            System.arraycopy(row, 0, output, start + 1, row.length);
            return;
        }
        for (int i = 0; i < row.length; i++) {
            int left = i < 4 ? 0 : row[i - 4] & 255;
            int above = previous[i] & 255;
            int diagonal = i < 4 ? 0 : previous[i - 4] & 255;
            int predicted;
            switch (kind) {
                case 1: predicted = left; break;
                case 2: predicted = above; break;
                case 3: predicted = (left + above) >>> 1; break;
                default: predicted = paeth(left, above, diagonal);
            }
            output[start + i + 1] = (byte) ((row[i] & 255) - predicted);
        }
    }

    private static int paeth(int left, int above, int diagonal) {
        int p = left + above - diagonal;
        int a = Math.abs(p - left), b = Math.abs(p - above), c = Math.abs(p - diagonal);
        return a <= b && a <= c ? left : b <= c ? above : diagonal;
    }

    private static void writeCompressed(DataOutputStream output, CRC32 crc, Deflater deflater,
            byte[] compressed) throws IOException {
        int length = deflater.deflate(compressed);
        if (length != 0) {
            writeChunk(output, crc, IDAT, compressed, length);
        }
    }

    private static void writeChunk(DataOutputStream output, CRC32 crc, int type, byte[] data,
            int length) throws IOException {
        crc.reset();
        crc.update(type >>> 24);
        crc.update(type >>> 16);
        crc.update(type >>> 8);
        crc.update(type);
        crc.update(data, 0, length);
        output.writeInt(length);
        output.writeInt(type);
        output.write(data, 0, length);
        output.writeInt((int) crc.getValue());
    }

    private static void checkCancelled(Cancelled cancelled) throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException("Quote PNG encoding interrupted");
        }
        if (cancelled.isCancelled()) {
            throw new CancellationException("Quote PNG encoding cancelled");
        }
    }

    private static final class StripPaint implements Runnable {
        private final Bitmap bitmap;
        private final int width;
        private final int top;
        private final int rows;
        private final Painter painter;
        private final Cancelled cancelled;
        private final CountDownLatch finished = new CountDownLatch(1);
        private boolean running;
        private boolean abandoned;
        private Throwable failure;

        StripPaint(Bitmap bitmap, int width, int top, int rows, Painter painter, Cancelled cancelled) {
            this.bitmap = bitmap;
            this.width = width;
            this.top = top;
            this.rows = rows;
            this.painter = painter;
            this.cancelled = cancelled;
        }

        @Override
        public void run() {
            synchronized (this) {
                if (abandoned) {
                    return;
                }
                running = true;
            }

            try {
                if (cancelled.isCancelled()) {
                    throw new CancellationException("Quote PNG encoding cancelled");
                }
                Canvas canvas = new Canvas(bitmap);
                try {
                    canvas.translate(0, -top);
                    canvas.clipRect(0, top, width, top + rows);
                    painter.paint(canvas, top, rows);
                } finally {
                    canvas.setBitmap(null);
                }
            } catch (Throwable error) {
                failure = error;
            } finally {
                synchronized (this) {
                    running = false;
                    if (abandoned) {
                        bitmap.recycle();
                    }
                }
                finished.countDown();
            }
        }

        void await() throws Exception {
            long deadline = System.nanoTime() + PAINT_TIMEOUT_NANOS;
            for (;;) {
                checkCancelled(cancelled);
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new IOException("Timed out waiting for quote strip paint");
                }
                try {
                    if (finished.await(Math.min(remaining, CANCEL_POLL_NANOS), TimeUnit.NANOSECONDS)) {
                        break;
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw interrupted;
                }
            }
            checkCancelled(cancelled);
            if (failure instanceof Exception) {
                throw (Exception) failure;
            }
            if (failure instanceof Error) {
                throw (Error) failure;
            }
            if (failure != null) {
                throw new IOException("Quote strip paint failed", failure);
            }
        }

        boolean abandon(Handler main) {
            boolean releaseHere;
            synchronized (this) {
                abandoned = true;
                releaseHere = !running;
            }
            main.removeCallbacks(this);
            return releaseHere;
        }
    }
}
