/* Copyright (C) 2026 Ettacent */

package org.telegram.utils.recorder.round;

import androidx.annotation.Nullable;

import org.telegram.tlgen.TLGen_VideoMessageDisplayMetadata;
import org.telegram.tlgen.TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataShape;
import org.telegram.tlgen.TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataTrackMap;
import org.telegram.utils.roundvideo.RoundVideoShapes;

public final class SingleCameraShapeTrack {
    public static final int TIMEBASE = 90_000;
    private final RoundVideoDisplayLog log = new RoundVideoDisplayLog();
    private volatile int selected;
    private int submitted = -1;
    private long firstSampleUs = -1;
    private int size;

    public SingleCameraShapeTrack(int shape) {
        select(shape);
    }

    public void select(int shape) {
        selected = shape >= 0 && shape < RoundVideoShapes.COUNT ? shape : RoundVideoShapes.CIRCLE;
    }

    public int selected() {
        return selected;
    }

    public void submitted(long presentationNs, int side) {
        final int shape = selected;
        if (shape == submitted || side <= 0) return;
        final boolean first = submitted < 0;
        final long timeUs = presentationNs / 1000L;
        if (first) {
            size = side;
            final TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataTrackMap map =
                    new TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataTrackMap();
            map.primary = RoundVideoFramePacking.track(0, 0, side);
            log.add(timeUs, true, map);
        }
        final TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataShape event =
                new TLGen_VideoMessageTrackEventData_videoMessageTrackEventDataShape();
        event.shape = RoundVideoGlProcessor.shapeOf(shape);
        log.add(timeUs, first, event);
        submitted = shape;
    }

    public void written(long presentationUs) {
        if (firstSampleUs < 0) firstSampleUs = presentationUs;
        log.onVideoSample(presentationUs, Math.max(0, presentationUs - firstSampleUs));
    }

    @Nullable
    public TLGen_VideoMessageDisplayMetadata snapshot() {
        return log.build(TIMEBASE, size, size);
    }

    @Nullable
    public TLGen_VideoMessageDisplayMetadata finish(long startMs, long endMs) {
        if (startMs > 0 || endMs > 0) {
            log.keepRange(Math.max(0, startMs) * 1000L, endMs > 0 ? endMs * 1000L : Long.MAX_VALUE);
        }
        return snapshot();
    }
}
