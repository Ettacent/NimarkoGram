package org.telegram.utils.gallery;

import java.util.Arrays;

public final class GalleryMerge {

    private GalleryMerge() {
    }

    public static GalleryItem[] apply(GalleryItem[] previous, GalleryItem[] upserts, long[] presentKeys) {
        final GalleryItem[] sortedUpserts = upserts.clone();
        Arrays.sort(sortedUpserts, (a, b) -> Long.compare(a.key(), b.key()));
        final long[] upsertKeys = new long[sortedUpserts.length];
        for (int i = 0; i < sortedUpserts.length; i++) {
            upsertKeys[i] = sortedUpserts[i].key();
        }

        boolean changed = false;
        final GalleryItem[] kept = new GalleryItem[previous.length];
        int keptCount = 0;
        for (GalleryItem item : previous) {
            final long key = item.key();
            final int u = Arrays.binarySearch(upsertKeys, key);
            if (u >= 0) {
                if (item.sameContent(sortedUpserts[u])) {
                    sortedUpserts[u] = item;
                } else {
                    changed = true;
                }
                continue;
            }
            if (presentKeys != null && Arrays.binarySearch(presentKeys, key) < 0) {
                changed = true;
                continue;
            }
            kept[keptCount++] = item;
        }

        int addCount = 0;
        final GalleryItem[] added = new GalleryItem[sortedUpserts.length];
        for (GalleryItem item : sortedUpserts) {
            if (presentKeys != null && Arrays.binarySearch(presentKeys, item.key()) < 0) {
                continue;
            }
            added[addCount++] = item;
        }
        Arrays.sort(added, 0, addCount, GalleryItem.ORDER);

        if (!changed) {
            boolean anyNew = false;
            for (int i = 0; i < addCount; i++) {
                if (!containsSame(previous, added[i])) {
                    anyNew = true;
                    break;
                }
            }
            if (!anyNew) {
                return previous;
            }
        }

        return GallerySnapshot.merge(kept, 0, keptCount, added, 0, addCount);
    }

    private static boolean containsSame(GalleryItem[] sorted, GalleryItem item) {
        final int index = Arrays.binarySearch(sorted, item, GalleryItem.ORDER);
        return index >= 0 && sorted[index] == item;
    }

    public static long[] sortedKeys(GalleryItem[] items) {
        final long[] keys = new long[items.length];
        for (int i = 0; i < items.length; i++) {
            keys[i] = items[i].key();
        }
        Arrays.sort(keys);
        return keys;
    }
}
