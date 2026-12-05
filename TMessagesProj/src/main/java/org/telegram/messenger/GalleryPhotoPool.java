/* Modifications Copyright (C) 2026 Ettacent */
package org.telegram.messenger;

import android.util.LongSparseArray;

import androidx.annotation.MainThread;

import org.telegram.utils.gallery.GalleryItem;
import org.telegram.utils.gallery.GallerySnapshot;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;

@MainThread
public final class GalleryPhotoPool {

    public interface Keep {
        boolean keep(MediaController.PhotoEntry entry);
    }

    private static final class Slot {
        GalleryItem item;
        final MediaController.PhotoEntry entry;

        Slot(GalleryItem item, MediaController.PhotoEntry entry) {
            this.item = item;
            this.entry = entry;
        }
    }

    private final LongSparseArray<Slot> slots = new LongSparseArray<>();

    public MediaController.PhotoEntry get(GalleryItem item) {
        Slot slot = slots.get(item.key());
        if (slot == null) {
            slot = new Slot(item, newEntry(item));
            slots.put(item.key(), slot);
        }
        return slot.entry;
    }

    public GalleryItem itemOf(MediaController.PhotoEntry entry) {
        final Slot slot = entry != null ? slots.get(GalleryItem.key(entry.imageId, entry.isVideo)) : null;
        return slot != null && slot.entry == entry ? slot.item : null;
    }

    public int size() {
        return slots.size();
    }

    public void sync(GallerySnapshot snapshot, Keep keep) {
        for (int i = slots.size() - 1; i >= 0; i--) {
            final Slot slot = slots.valueAt(i);
            GalleryItem current = snapshot.find(slot.item.id, slot.item.video);
            if (current == null) {
                if (!keep.keep(slot.entry)) {
                    slots.removeAt(i);
                }
            } else if (current != slot.item) {
                slot.entry.updateFromGallery(current);
                slot.item = current;
            }
        }
    }

    public void clear() {
        slots.clear();
    }

    public List<MediaController.PhotoEntry> listOf(GalleryItem[] items) {
        return new Entries(items, this);
    }

    private static final class Entries extends AbstractList<MediaController.PhotoEntry> implements RandomAccess {
        private final GalleryItem[] items;
        private final GalleryPhotoPool pool;

        Entries(GalleryItem[] items, GalleryPhotoPool pool) {
            this.items = items;
            this.pool = pool;
        }

        @Override
        public MediaController.PhotoEntry get(int index) {
            return pool.get(items[index]);
        }

        @Override
        public int size() {
            return items.length;
        }

        @Override
        public int indexOf(Object o) {
            final GalleryItem item = o instanceof MediaController.PhotoEntry ? pool.itemOf((MediaController.PhotoEntry) o) : null;
            if (item == null) {
                return -1;
            }
            final int index = Arrays.binarySearch(items, item, GalleryItem.ORDER);
            if (index >= 0 && items[index] == item) {
                return index;
            }
            for (int i = 0; i < items.length; i++) {
                if (items[i].sameRow(item)) {
                    return i;
                }
            }
            return -1;
        }

        @Override
        public int lastIndexOf(Object o) {
            return indexOf(o);
        }

        @Override
        public boolean contains(Object o) {
            return indexOf(o) >= 0;
        }
    }

    public static MediaController.PhotoEntry newEntry(GalleryItem item) {
        return new MediaController.PhotoEntry(item.bucketId, item.id, item.date, item.path, item.orientation, item.duration, item.video, item.width, item.height, item.size);
    }
}
