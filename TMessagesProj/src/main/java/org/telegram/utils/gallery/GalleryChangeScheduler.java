package org.telegram.utils.gallery;

final class GalleryChangeScheduler {

    private final long firstDelay;
    private final long minInterval;
    private final long quietDelay;

    private long scheduledAt = -1;
    private long lastRunAt = Long.MIN_VALUE / 2;

    GalleryChangeScheduler(long firstDelay, long minInterval, long quietDelay) {
        this.firstDelay = firstDelay;
        this.minInterval = minInterval;
        this.quietDelay = quietDelay;
    }

    long onChange(long now, boolean cheapUpdates) {
        if (!cheapUpdates) {
            scheduledAt = now + quietDelay;
            return scheduledAt;
        }
        if (scheduledAt < 0) {
            scheduledAt = Math.max(now + firstDelay, lastRunAt + minInterval);
        }
        return scheduledAt;
    }

    void onRun(long now) {
        scheduledAt = -1;
        lastRunAt = now;
    }

    void cancel() {
        scheduledAt = -1;
    }

    boolean isScheduled() {
        return scheduledAt >= 0;
    }
}
