package org.telegram.utils.roundvideo;

import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

public final class RoundVideoExport {

    private static final long PROGRESS_INTERVAL_MS = 250;

    private RoundVideoExport() {
    }

    public static boolean isNeeded(MessageObject message) {
        return message != null && message.isRoundVideo() && message.getVideoDisplayMetadata() != null;
    }

    @WorkerThread
    @Nullable
    public static File export(MessageObject message, File source, AtomicBoolean cancelled, @Nullable Utilities.Callback<Float> onProgress) {
        if (!isNeeded(message) || source == null || !source.exists()) {
            return null;
        }
        final int timebase = Mp4Timescale.read(source);
        final RoundVideoTimeline timeline = timebase > 0 ? message.compileRoundVideoTimeline(timebase) : null;
        if (timeline == null) {
            return null;
        }
        final File output = new File(AndroidUtilities.getCacheDir(), "round_export_" + message.getDocument().id + "_" + System.nanoTime() + ".mp4");

        final HandlerThread thread = new HandlerThread("RoundVideoExport");
        thread.start();
        final Handler handler = new Handler(thread.getLooper());
        final CountDownLatch done = new CountDownLatch(1);
        final boolean[] success = new boolean[1];
        final Transformer[] transformer = new Transformer[1];
        final ProgressHolder progress = new ProgressHolder();

        final Runnable poll = new Runnable() {
            @Override
            public void run() {
                if (transformer[0] == null || done.getCount() == 0) {
                    return;
                }
                if (cancelled.get()) {
                    transformer[0].cancel();
                    done.countDown();
                    return;
                }
                if (onProgress != null && transformer[0].getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress.run(progress.progress / 100f);
                }
                handler.postDelayed(this, PROGRESS_INTERVAL_MS);
            }
        };
        handler.post(() -> {
            try {
                final EditedMediaItem item = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(source)))
                    .setEffects(new Effects(Collections.emptyList(), Collections.singletonList(new RoundVideoEffect(timeline, 0, true))))
                    .build();
                transformer[0] = new Transformer.Builder(ApplicationLoader.applicationContext)
                    .setLooper(thread.getLooper())
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .addListener(new Transformer.Listener() {
                        @Override
                        public void onCompleted(Composition composition, ExportResult exportResult) {
                            success[0] = true;
                            done.countDown();
                        }

                        @Override
                        public void onError(Composition composition, ExportResult exportResult, ExportException exportException) {
                            FileLog.e(exportException);
                            done.countDown();
                        }
                    })
                    .build();
                transformer[0].start(item, output.getAbsolutePath());
                handler.post(poll);
            } catch (Exception e) {
                FileLog.e(e);
                done.countDown();
            }
        });
        try {
            done.await();
        } catch (InterruptedException e) {
            handler.post(() -> {
                if (transformer[0] != null) {
                    transformer[0].cancel();
                }
            });
            Thread.currentThread().interrupt();
        }
        thread.quitSafely();
        if (!success[0]) {
            output.delete();
            return null;
        }
        return output;
    }
}
