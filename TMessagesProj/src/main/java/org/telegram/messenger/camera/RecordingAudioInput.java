/* Copyright (C) 2026 Ettacent */

package org.telegram.messenger.camera;

import android.media.AudioRecord;
import android.media.MediaCodec;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

public final class RecordingAudioInput<T extends RecordingAudioInput.Buffer> {
    private static final int BUFFER_LIMIT = 10;
    private static final int FRAME_BYTES = 2;

    public static class Buffer {
        public static final int MAX_SAMPLES = 10;
        public final ByteBuffer[] buffer = new ByteBuffer[MAX_SAMPLES];
        public final long[] offset = new long[MAX_SAMPLES];
        public final int[] read = new int[MAX_SAMPLES];
        public int results;
        public int lastWroteBuffer;
        public boolean last;

        public Buffer() {
            for (int i = 0; i < MAX_SAMPLES; i++) {
                try {
                    buffer[i] = ByteBuffer.allocateDirect(2048);
                } catch (OutOfMemoryError unavailable) {
                    buffer[i] = ByteBuffer.allocate(2048);
                }
                buffer[i].order(ByteOrder.nativeOrder());
            }
        }
    }

    private final Supplier<T> factory;
    private final long maxDurationUs;
    private final ArrayBlockingQueue<T> available = new ArrayBlockingQueue<>(BUFFER_LIMIT);
    private final ArrayDeque<T> pending = new ArrayDeque<>(BUFFER_LIMIT);
    private int allocated;
    private int sampleRate;
    private long offsetUs;
    private long firstUs;
    private long baseUs;
    private long nextUs;
    private boolean ended;
    private boolean cutoff;

    public RecordingAudioInput(Supplier<T> factory, long maxDurationUs) {
        this.factory = factory;
        this.maxDurationUs = maxDurationUs;
    }

    public void start(int sampleRate, boolean resume) {
        if (sampleRate <= 0) throw new IllegalArgumentException("Invalid audio sample rate");
        this.sampleRate = sampleRate;
        pending.clear();
        available.clear();
        allocated = 0;
        offsetUs = 0;
        firstUs = -1;
        if (!resume) nextUs = 0;
        baseUs = nextUs;
        ended = false;
        cutoff = false;
        try {
            for (int i = 0; i < 3; i++) {
                available.add(factory.get());
                allocated++;
            }
        } catch (OutOfMemoryError exhausted) {
            available.clear();
            throw new IllegalStateException("Recording buffer allocation failed", exhausted);
        }
    }

    public static int read(AudioRecord recorder, ByteBuffer dst, BooleanSupplier active) {
        dst.clear();
        int received = 0;
        while (received < dst.capacity() && active.getAsBoolean() && !Thread.currentThread().isInterrupted()) {
            int remaining = dst.capacity() - received;
            int n;
            if (dst.isDirect()) {
                dst.position(received);
                n = recorder.read(received == 0 ? dst : dst.slice(), remaining, AudioRecord.READ_NON_BLOCKING);
            } else {
                n = recorder.read(dst.array(), dst.arrayOffset() + received, remaining, AudioRecord.READ_NON_BLOCKING);
            }
            if (n < 0) return n;
            if (n == 0) {
                java.util.concurrent.locks.LockSupport.parkNanos(4_000_000L);
            } else {
                received += n;
            }
        }
        dst.position(0);
        dst.limit(received);
        return received;
    }

    public T acquire() throws InterruptedException {
        T block = available.poll();
        if (block == null && allocated < BUFFER_LIMIT) {
            try {
                block = factory.get();
                allocated++;
            } catch (OutOfMemoryError exhausted) {
                allocated = BUFFER_LIMIT;
            }
        }
        if (block == null) block = available.poll(400, TimeUnit.MILLISECONDS);
        if (block != null) {
            block.results = Buffer.MAX_SAMPLES;
            block.lastWroteBuffer = 0;
            block.last = false;
        }
        return block;
    }

    public void release(T block) {
        available.offer(block);
    }

    public boolean submit(T block, long videoFirstUs) {
        if (ended || cutoff || videoFirstUs < 0 || block.results <= 0) {
            release(block);
            return false;
        }
        if (firstUs < 0) {
            if (Math.abs(videoFirstUs - block.offset[0]) > 10_000_000L) {
                offsetUs = videoFirstUs - block.offset[0];
            }
            int from = 0;
            while (from < block.results && block.offset[from] + offsetUs < videoFirstUs) from++;
            if (from == block.results) {
                release(block);
                return false;
            }
            firstUs = block.offset[from];
            block.lastWroteBuffer = from;
        }
        pending.addLast(block);
        return true;
    }

    public void feed(MediaCodec codec, long videoEndUs, boolean finish) {
        if (ended || codec == null) return;
        for (int attempt = 0; attempt < Buffer.MAX_SAMPLES; attempt++) {
            T block = pending.peekFirst();
            if (block == null && !finish) return;
            int index = codec.dequeueInputBuffer(0);
            if (index < 0) return;
            if (block == null) {
                codec.queueInputBuffer(index, 0, 0, nextUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                ended = true;
                return;
            }
            ByteBuffer dst = codec.getInputBuffer(index);
            if (dst == null || dst.capacity() < FRAME_BYTES) {
                throw new IllegalStateException("Missing audio encoder input");
            }
            dst.clear();
            int first = block.lastWroteBuffer;
            long timeUs = baseUs + block.offset[first] - firstUs
                    + durationUs(block.buffer[first].position());
            while (block.lastWroteBuffer < block.results && dst.remaining() >= FRAME_BYTES) {
                int sample = block.lastWroteBuffer;
                long sampleUs = block.offset[sample];
                if (videoEndUs >= 0 && (sampleUs + offsetUs >= videoEndUs
                        || sampleUs - firstUs >= maxDurationUs)) {
                    cutoff = true;
                    break;
                }
                ByteBuffer src = block.buffer[sample];
                int limit = src.limit();
                int count = Math.min(src.remaining(), dst.remaining());
                count -= count % FRAME_BYTES;
                if (count > 0) {
                    src.limit(src.position() + count);
                    dst.put(src);
                    src.limit(limit);
                }
                if (src.remaining() >= FRAME_BYTES) break;
                block.lastWroteBuffer++;
            }
            int bytes = dst.position();
            long presentationUs = Math.max(nextUs, timeUs);
            codec.queueInputBuffer(index, 0, bytes, presentationUs, 0);
            if (bytes > 0) nextUs = presentationUs + durationUs(bytes);
            if (cutoff) {
                while (!pending.isEmpty()) release(pending.removeFirst());
                if (!finish) return;
            } else if (block.lastWroteBuffer == block.results) {
                release(pending.removeFirst());
            }
        }
    }

    private long durationUs(int byteCount) {
        return byteCount * 1_000_000L / (FRAME_BYTES * (long) sampleRate);
    }
}
