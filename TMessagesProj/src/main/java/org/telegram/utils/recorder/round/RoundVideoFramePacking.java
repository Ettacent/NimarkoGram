package org.telegram.utils.recorder.round;

import org.telegram.tlgen.*;

final class RoundVideoFramePacking {

    static final int BIG = 0;
    static final int SMALL = 1;

    private RoundVideoFramePacking() {}

    static int frameHeight(int side) {
        final float scale = side / 480f;
        return (side + Math.round(16 * scale) + Math.round(224 * scale) + 15) / 16 * 16;
    }

    static void slot(int slot, int side, int frameHeight, int[] out) {
        out[0] = 0;
        if (slot == BIG) {
            out[1] = frameHeight - side;
            out[2] = side;
        } else {
            out[1] = 0;
            out[2] = Math.round(224 * side / 480f);
        }
    }

    static TLGen_VideoMessageMappedTrack track(int left, int top, int side) {
        final TLGen_VideoMessageMappedTrack track = new TLGen_VideoMessageMappedTrack();
        track.rect = new TLGen_Rect();
        track.rect.x = left * 10;
        track.rect.y = top * 10;
        track.rect.w = side * 10;
        track.rect.h = side * 10;
        return track;
    }
}
