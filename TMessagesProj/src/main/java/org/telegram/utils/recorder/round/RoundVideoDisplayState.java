package org.telegram.utils.recorder.round;

import org.telegram.utils.roundvideo.RoundVideoDualLayout;
import org.telegram.utils.roundvideo.RoundVideoShapes;

final class RoundVideoDisplayState {

    static final int DUAL = 1;
    static final int SWAPPED = 2;

    volatile int shape = RoundVideoShapes.CIRCLE;
    volatile int layout;
    volatile int corner = RoundVideoDualLayout.TOP_RIGHT;
    volatile boolean dragging;
    volatile float pipX, pipY;
}
