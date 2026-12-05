/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.utils.gallery;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.SystemClock;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;

import androidx.annotation.MainThread;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.annotation.WorkerThread;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;

import java.io.File;
import java.util.ArrayList;

public final class GalleryStore {

    public interface Listener {
        @WorkerThread
        default Object onPrepare(@Nullable GallerySnapshot previous, GallerySnapshot current) {
            return null;
        }

        @MainThread
        void onGalleryUpdate(@Nullable GallerySnapshot previous, GallerySnapshot current, Object prepared, int[] guids);
    }

    private static final long CHANGE_FIRST_DELAY_MS = 300;
    private static final long CHANGE_MIN_INTERVAL_MS = 1000;
    private static final long CHANGE_QUIET_DELAY_MS = 2000;

    private static volatile GalleryStore instance;

    public static GalleryStore getInstance() {
        GalleryStore local = instance;
        if (local == null) {
            synchronized (GalleryStore.class) {
                local = instance;
                if (local == null) {
                    instance = local = new GalleryStore();
                }
            }
        }
        return local;
    }

    @Nullable
    public static GalleryStore peek() {
        return instance;
    }

    public interface Handler<T> {
        void onGalleryUpdate(T owner, GallerySnapshot current, int[] guids);
    }

    public static <T> Listener weakListener(T owner, Handler<T> handler) {
        final java.lang.ref.WeakReference<T> ref = new java.lang.ref.WeakReference<>(owner);
        return new Listener() {
            @Override
            public void onGalleryUpdate(@Nullable GallerySnapshot previous, GallerySnapshot current, Object prepared, int[] guids) {
                final T o = ref.get();
                if (o == null) {
                    getInstance().removeListener(this);
                    return;
                }
                handler.onGalleryUpdate(o, current, guids);
            }
        };
    }

    private final DispatchQueue queue = new DispatchQueue("galleryStore", true, Process.THREAD_PRIORITY_BACKGROUND);
    private final GalleryUpdater updater;
    private final ArrayList<Listener> listeners = new ArrayList<>();

    private GallerySnapshot snapshot;
    private boolean requested;
    private boolean running;
    private int scanAccess = -1;
    private boolean accessChangedDuringScan;
    private int pendingMode = -1;
    private final ArrayList<Integer> pendingGuids = new ArrayList<>();
    private boolean changedWhilePaused;
    private boolean observing;
    private final Runnable changeRunnable = this::onChangeDelayed;
    private final GalleryChangeScheduler changeScheduler = new GalleryChangeScheduler(CHANGE_FIRST_DELAY_MS, CHANGE_MIN_INTERVAL_MS, CHANGE_QUIET_DELAY_MS);
    private volatile boolean incrementalUpdates;

    private GalleryStore() {
        String cameraFolder = null;
        try {
            cameraFolder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).getAbsolutePath() + "/Camera/";
        } catch (Exception e) {
            FileLog.e(e);
        }
        updater = new GalleryUpdater(new MediaStoreGallerySource(ApplicationLoader.applicationContext), names(), cameraFolder);
    }

    private static GallerySnapshot.Names names() {
        return new GallerySnapshot.Names(
            LocaleController.getString(R.string.AllMedia),
            LocaleController.getString(R.string.AllPhotos),
            LocaleController.getString(R.string.AllVideos),
            LocaleController.getString(R.string.InternalStorage),
            VOLUME_ROOTS
        );
    }

    private static final GallerySnapshot.VolumeRoots VOLUME_ROOTS = new GallerySnapshot.VolumeRoots() {
        private ArrayList<File> roots;
        private long rootsTime;

        @Override
        public synchronized String rootName(String dir) {
            if ("/sdcard".equals(dir)) {
                return LocaleController.getString(R.string.InternalStorage);
            }
            final long now = SystemClock.elapsedRealtime();
            if (roots == null || now - rootsTime > VOLUME_ROOTS_TTL_MS) {
                roots = AndroidUtilities.getRootDirs();
                rootsTime = now;
            }
            for (int i = 0; i < roots.size(); i++) {
                final File root = roots.get(i);
                if (!dir.equals(root.getAbsolutePath())) {
                    continue;
                }
                if (i == 0) {
                    return LocaleController.getString(R.string.InternalStorage);
                }
                String description = null;
                if (Build.VERSION.SDK_INT >= 24) {
                    description = StorageVolumes.description(root);
                }
                return description != null && !description.isEmpty() ? description : LocaleController.getString(R.string.SdCard);
            }
            return null;
        }
    };
    private static final long VOLUME_ROOTS_TTL_MS = 10_000;

    @RequiresApi(24)
    private static final class StorageVolumes {

        @Nullable
        static String description(File root) {
            try {
                final StorageManager manager = (StorageManager) ApplicationLoader.applicationContext.getSystemService(Context.STORAGE_SERVICE);
                final StorageVolume volume = manager != null ? manager.getStorageVolume(root) : null;
                return volume != null ? volume.getDescription(ApplicationLoader.applicationContext) : null;
            } catch (Exception e) {
                FileLog.e(e);
                return null;
            }
        }
    }

    @MainThread
    @Nullable
    public GallerySnapshot snapshot() {
        return snapshot;
    }

    @MainThread
    public boolean isLoading() {
        return running || pendingMode >= 0;
    }

    @MainThread
    public void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    @MainThread
    public void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    @MainThread
    public void load(int guid) {
        requested = true;
        startObserving();
        request(snapshot == null && !running ? GalleryUpdater.MODE_FULL : GalleryUpdater.MODE_UPDATE, guid);
    }

    @MainThread
    public void onResume() {
        if (!requested) {
            return;
        }
        AndroidUtilities.cancelRunOnUIThread(changeRunnable);
        final boolean changed = changedWhilePaused || changeScheduler.isScheduled();
        changeScheduler.cancel();
        changedWhilePaused = false;
        request(changed ? GalleryUpdater.MODE_UPDATE : GalleryUpdater.MODE_CHECK, 0);
    }

    @MainThread
    public void refreshAfterPermissionChange() {
        if (requested && scanAccess != MediaStoreGallerySource.readAccess()) {
            accessChangedDuringScan = running;
            reload(0);
        }
    }

    @MainThread
    public void reload(int guid) {
        requested = true;
        startObserving();
        request(GalleryUpdater.MODE_FULL, guid);
    }

    @MainThread
    private void request(int mode, int guid) {
        if (guid != 0 && !pendingGuids.contains(guid)) {
            pendingGuids.add(guid);
        }
        pendingMode = Math.max(pendingMode, mode);
        if (!running) {
            runPending();
        }
    }

    @MainThread
    private void runPending() {
        final int mode = pendingMode;
        if (mode < 0) {
            return;
        }
        pendingMode = -1;
        final int[] guids = new int[pendingGuids.size()];
        for (int i = 0; i < guids.length; i++) {
            guids[i] = pendingGuids.get(i);
        }
        pendingGuids.clear();
        running = true;
        scanAccess = MediaStoreGallerySource.readAccess();
        accessChangedDuringScan = false;
        final GallerySnapshot previous = snapshot;
        final Listener[] targets = listeners.toArray(new Listener[0]);
        queue.postRunnable(() -> {
            final long start = SystemClock.elapsedRealtime();
            final long cpuStart = SystemClock.currentThreadTimeMillis();
            GalleryUpdater.Result result = null;
            boolean succeeded = false;
            try {
                updater.setNames(names());
                result = updater.update(mode);
                incrementalUpdates = updater.isIncremental();
                succeeded = true;
            } catch (Throwable e) {
                FileLog.e(e);
            }
            final GallerySnapshot updated = succeeded ? updater.snapshot() : null;
            final GallerySnapshot current = updated != null ? updated : previous == null ? GallerySnapshot.EMPTY : null;
            if (BuildVars.LOGS_ENABLED) {
                FileLog.d("gallery: mode " + mode + (result == null ? " no change" : (result.full ? " full" : " incremental") + ", " + result.rowsRead + " rows read, " + current.size() + " items")
                    + " in " + (SystemClock.elapsedRealtime() - start) + " ms, cpu " + (SystemClock.currentThreadTimeMillis() - cpuStart) + " ms");
            }
            final boolean changed = current != null && current != previous;
            final Object[] prepared = new Object[targets.length];
            if (current != null && (changed || guids.length > 0)) {
                for (int i = 0; i < targets.length; i++) {
                    try {
                        prepared[i] = targets[i].onPrepare(previous, current);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            }
            AndroidUtilities.runOnUIThread(() -> {
                running = false;
                if (accessChangedDuringScan || scanAccess != MediaStoreGallerySource.readAccess()) {
                    for (int guid : guids) {
                        if (!pendingGuids.contains(guid)) {
                            pendingGuids.add(guid);
                        }
                    }
                    request(GalleryUpdater.MODE_FULL, 0);
                    return;
                }
                if (updated == null) {
                    scanAccess = -1;
                }
                if (current != null && (changed || guids.length > 0)) {
                    if (updated != null) {
                        snapshot = current;
                    }
                    for (int i = 0; i < targets.length; i++) {
                        if (listeners.contains(targets[i])) {
                            targets[i].onGalleryUpdate(previous, current, prepared[i], guids);
                        }
                    }
                    final Listener[] now = listeners.toArray(new Listener[0]);
                    for (Listener listener : now) {
                        if (indexOf(targets, listener) < 0 && listeners.contains(listener)) {
                            listener.onGalleryUpdate(previous, current, null, guids);
                        }
                    }
                }
                runPending();
            });
        });
    }

    private static int indexOf(Listener[] array, Listener listener) {
        for (int i = 0; i < array.length; i++) {
            if (array[i] == listener) {
                return i;
            }
        }
        return -1;
    }

    @MainThread
    private void startObserving() {
        if (observing) {
            return;
        }
        observing = true;
        final ContentObserver observer = new ContentObserver(null) {
            @Override
            public void onChange(boolean selfChange) {
                AndroidUtilities.runOnUIThread(() -> {
                    final long now = SystemClock.uptimeMillis();
                    final long runAt = changeScheduler.onChange(now, incrementalUpdates);
                    AndroidUtilities.cancelRunOnUIThread(changeRunnable);
                    AndroidUtilities.runOnUIThread(changeRunnable, Math.max(0, runAt - now));
                });
            }
        };
        try {
            ApplicationLoader.applicationContext.getContentResolver().registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer);
            ApplicationLoader.applicationContext.getContentResolver().registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    @MainThread
    private void onChangeDelayed() {
        changeScheduler.onRun(SystemClock.uptimeMillis());
        if (ApplicationLoader.mainInterfacePaused) {
            changedWhilePaused = true;
            return;
        }
        request(GalleryUpdater.MODE_UPDATE, 0);
    }
}
