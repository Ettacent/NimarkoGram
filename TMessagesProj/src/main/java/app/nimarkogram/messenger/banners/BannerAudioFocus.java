/* Modifications Copyright (C) 2026 Ettacent */

package app.nimarkogram.messenger.banners;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.VideoPlaybackFocus;
import org.telegram.ui.Components.VideoPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.BooleanSupplier;

final class BannerAudioFocus implements VideoPlayer.CustomAudioFocusDelegate {
    private final Set<VideoPlayer> players = Collections.newSetFromMap(new IdentityHashMap<>());
    private final BooleanSupplier isBannerVisible;
    private final Runnable reconcileProfileMusic = this::reconcileProfileMusic;
    private VideoPlaybackFocus focus;
    private boolean yieldedToProfileMusic;
    private boolean attempted;
    private boolean granted;
    private long generation;
    private final VideoPlaybackFocus.Client client = new VideoPlaybackFocus.Client() {
        public boolean isCurrent() { return !players.isEmpty(); }
        public boolean canPlayAudio() {
            MediaController media = MediaController.getInstance();
            return isBannerVisible.getAsBoolean() && !media.hasProfileMusicAudioPriority()
                    && media.canStartVideoPlayback();
        }
        public void pauseForFocus() {
            granted = false;
            applyGrant();
            if (focus != null && !focus.canAutoStart()) focus.finish(this);
        }
        public void resumeForFocus() {
            granted = true;
            applyGrant();
        }
    };

    BannerAudioFocus(BooleanSupplier isBannerVisible) {
        this.isBannerVisible = isBannerVisible;
    }

    void onProfileMusicPlaybackChanged() {
        if (players.isEmpty()) return;
        if (MediaController.getInstance().hasProfileMusicAudioPriority()) yieldToProfileMusic();
        if (yieldedToProfileMusic) {
            AndroidUtilities.cancelRunOnUIThread(reconcileProfileMusic);
            AndroidUtilities.runOnUIThread(reconcileProfileMusic);
        }
    }

    void onAudioBecomingNoisy() {
        if (yieldedToProfileMusic) attempted = true;
    }

    private void reconcileProfileMusic() {
        if (players.isEmpty() || MediaController.getInstance().hasProfileMusicAudioPriority()) return;
        yieldedToProfileMusic = false;
        requestFocus();
    }

    private void yieldToProfileMusic() {
        if (yieldedToProfileMusic) return;
        yieldedToProfileMusic = true;
        if (focus != null && focus.hasLease(client) && focus.canAutoStart()) attempted = false;
        ++generation;
        granted = false;
        applyGrant();
        if (focus != null) focus.finish(client);
    }

    @Override
    public void onPlaybackChanged(VideoPlayer player, boolean audible) {
        if (!audible) {
            if (!players.remove(player)) return;
            player.setCustomAudioFocusGranted(this, false);
            if (players.isEmpty()) {
                AndroidUtilities.cancelRunOnUIThread(reconcileProfileMusic);
                yieldedToProfileMusic = granted = attempted = false;
                ++generation;
                if (focus != null) focus.finish(client);
            }
            return;
        }
        if (!players.add(player)) return;
        if (MediaController.getInstance().hasProfileMusicAudioPriority()) {
            yieldToProfileMusic();
        } else if (!yieldedToProfileMusic) {
            requestFocus();
        }
        player.setCustomAudioFocusGranted(this, granted);
    }

    private void requestFocus() {
        if (!attempted && isBannerVisible.getAsBoolean()) {
            final long request = ++generation;
            attempted = true;
            if (focus == null) {
                focus = new VideoPlaybackFocus();
                focus.attach(client);
            }
            boolean result = focus.beforePlay(client, true);
            if (generation == request) granted = result && !players.isEmpty();
        }
        applyGrant();
    }

    @Override
    public void onReleased(VideoPlayer player) {
        onPlaybackChanged(player, false);
    }

    private void applyGrant() {
        for (VideoPlayer player : new ArrayList<>(players)) {
            if (players.contains(player)) player.setCustomAudioFocusGranted(this, granted);
        }
    }
}
