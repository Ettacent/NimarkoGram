/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.utils.roundvideo;

import androidx.annotation.UiThread;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.Utilities;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.WeakHashMap;

public final class RoundVideoTimebase {

    private static final HashMap<Long, long[]> known = new HashMap<>();
    private static final HashSet<Long> pending = new HashSet<>();
    private static final HashMap<Long, ArrayList<Runnable>> waiting = new HashMap<>();

    private static final WeakHashMap<Runnable, Long> observers = new WeakHashMap<>();

    @UiThread
    public static void requestWeak(long documentId, File file, Runnable observer) {
        if (observer == null) {
            request(documentId, file, null);
            return;
        }
        if (known.containsKey(documentId)) {
            observers.remove(observer);
            return;
        }
        Long old = observers.get(observer);
        if (old == null || old != documentId) observers.put(observer, documentId);
        request(documentId, file, null);
    }

    @UiThread
    public static void cancelWeak(Runnable observer) {
        if (observer != null) observers.remove(observer);
    }

    private static void notifyObservers(long documentId) {
        ArrayList<Runnable> ready = null;
        Iterator<Map.Entry<Runnable, Long>> it = observers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Runnable, Long> entry = it.next();
            if (entry.getValue() != documentId) continue;
            Runnable runnable = entry.getKey();
            it.remove();
            if (runnable != null) {
                if (ready == null) ready = new ArrayList<>();
                ready.add(runnable);
            }
        }
        if (ready != null) for (Runnable runnable : ready) runnable.run();
    }

    private RoundVideoTimebase() {
    }

    @UiThread
    public static int get(long documentId) {
        final long[] track = known.get(documentId);
        return track != null ? (int) track[0] : 0;
    }

    @UiThread
    public static long getDurationMs(long documentId) {
        final long[] track = known.get(documentId);
        return track != null ? track[1] : 0;
    }

    @UiThread
    public static void request(long documentId, File file, Runnable onReady) {
        if (known.containsKey(documentId)) {
            return;
        }
        if (onReady != null) {
            ArrayList<Runnable> list = waiting.get(documentId);
            if (list == null) {
                waiting.put(documentId, list = new ArrayList<>());
            }
            if (!list.contains(onReady)) {
                list.add(onReady);
            }
        }
        if (file == null || !pending.add(documentId)) {
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            final long[] track = Mp4Timescale.readTrack(file);
            AndroidUtilities.runOnUIThread(() -> {
                pending.remove(documentId);
                if (track != null) {
                    known.put(documentId, track);
                    notifyObservers(documentId);
                    final ArrayList<Runnable> list = waiting.remove(documentId);
                    if (list != null) {
                        for (Runnable runnable : list) {
                            runnable.run();
                        }
                    }
                }
            });
        });
    }
}
