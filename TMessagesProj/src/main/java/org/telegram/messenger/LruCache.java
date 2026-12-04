/* Modifications Copyright (C) 2026 Ettacent */

/*
 * This is the source code of Telegram for Android v. 5.x.x.
 * It is licensed under GNU GPL v. 2 or later.
 * You should have received a copy of the license in this archive (see LICENSE).
 *
 * Copyright Nikolai Kudashov, 2013-2018.
 */

package org.telegram.messenger;

import java.util.ArrayList;
import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Static library version of {@link android.util.LruCache}. Used to write apps
 * that run on API levels prior to 12. When running on API level 12 or above,
 * this implementation is still used; it does not try to switch to the
 * framework's implementation. See the framework SDK documentation for a class
 * overview.
 */
public class LruCache<T> {
    private static final class CacheEntry<T> {
        final T value;
        final int size;

        CacheEntry(T value, int size) {
            this.value = value;
            this.size = size;
        }
    }

    private final LinkedHashMap<String, CacheEntry<T>> map;
    private final LinkedHashMap<String, ArrayList<String>> mapFilters;

    /** Size of this cache in units. Not necessarily the number of elements. */
    private volatile long size;
    private int maxSize;

    /**
     * @param maxSize for caches that do not override {@link #sizeOf}, this is
     *     the maximum number of entries in the cache. For all other caches,
     *     this is the maximum sum of the sizes of the entries in this cache.
     */
    public LruCache(int maxSize) {
        if (maxSize <= 0) {
            throw new IllegalArgumentException("maxSize <= 0");
        }
        this.maxSize = maxSize;
        this.map = new LinkedHashMap<>(0, 0.75f, true);
        this.mapFilters = new LinkedHashMap<>();
    }

    /**
     * Returns the value for {@code key} if it exists in the cache or can be
     * created by {@code #create}. If a value was returned, it is moved to the
     * head of the queue. This returns null if a value is not cached and cannot
     * be created.
     */
    public final T get(String key) {
        if (key == null) {
            throw new NullPointerException("key == null");
        }

        CacheEntry<T> mapValue;
        synchronized (this) {
            mapValue = map.get(key);
            if (mapValue != null) {
                return mapValue.value;
            }
        }
        return null;
    }

    public synchronized ArrayList<String> getFilterKeys(String key) {
        ArrayList<String> arr = mapFilters.get(key);
        if (arr != null) {
            return new ArrayList<>(arr);
        }
        return null;
    }

    public synchronized void moveToFront(String key) {
        map.get(key);
    }

    /**
     * Caches {@code value} for {@code key}. The value is moved to the head of
     * the queue.
     *
     * @return the previous value mapped by {@code key}.
     */
    public T put(String key, T value) {
        if (key == null || value == null) {
            throw new NullPointerException("key == null || value == null");
        }

        CacheEntry<T> previous;
        synchronized (this) {
            CacheEntry<T> entry = new CacheEntry<>(value, safeSizeOf(key, value));
            size += entry.size;
            previous = map.put(key, entry);
            if (previous != null) {
                size -= previous.size;
            }

            int separator = key.indexOf('@');
            if (separator >= 0) {
                String baseKey = key.substring(0, separator);
                String filter = key.substring(separator + 1);
                ArrayList<String> arr = mapFilters.get(baseKey);
                if (arr == null) {
                    arr = new ArrayList<>();
                    mapFilters.put(baseKey, arr);
                }
                if (!arr.contains(filter)) {
                    arr.add(filter);
                }
            }

        }
        if (previous != null) {
            entryRemoved(false, key, previous.value, value);
        }

        trimToSize(maxSize, key);
        return previous == null ? null : previous.value;
    }

    /**
     * @param maxSize the maximum size of the cache before returning. May be -1
     *     to evict even 0-sized elements.
     */
    private void trimToSize(int maxSize, String justAdded) {
        while (true) {
            String key = null;
            T value = null;
            synchronized (this) {
                if (size <= maxSize || map.isEmpty()) return;
                for (Map.Entry<String, CacheEntry<T>> entry : map.entrySet()) {
                    if (!entry.getKey().equals(justAdded)) {
                        key = entry.getKey();
                        value = entry.getValue().value;
                        break;
                    }
                }
                if (key == null) return;
                size -= map.remove(key).size;
                removeFilterKey(key);
            }

            entryRemoved(true, key, value, null);
        }
    }
    private void removeFilterKey(String key) {
        int separator = key.indexOf('@');
        if (separator < 0) return;
        String baseKey = key.substring(0, separator);
        ArrayList<String> arr = mapFilters.get(baseKey);
        if (arr == null) return;
        arr.remove(key.substring(separator + 1));
        if (arr.isEmpty()) mapFilters.remove(baseKey);
    }

    /**
     * Removes the entry for {@code key} if it exists.
     *
     * @return the previous value mapped by {@code key}.
     */
    public final T remove(String key) {
        if (key == null) {
            throw new NullPointerException("key == null");
        }

        CacheEntry<T> previous;
        synchronized (this) {
            previous = map.remove(key);
            if (previous != null) {
                size -= previous.size;
                removeFilterKey(key);
            }
        }

        if (previous != null) {

            entryRemoved(false, key, previous.value, null);
        }

        return previous == null ? null : previous.value;
    }
    
    public synchronized boolean contains(String key){
    	return map.containsKey(key);
    }

    /**
     * Called for entries that have been evicted or removed. This method is
     * invoked when a value is evicted to make space, removed by a call to
     * {@link #remove}, or replaced by a call to {@link #put}. The default
     * implementation does nothing.
     *
     * <p>The method is called without synchronization: other threads may
     * access the cache while this method is executing.
     *
     * @param evicted true if the entry is being removed to make space, false
     *     if the removal was caused by a {@link #put} or {@link #remove}.
     * @param newValue the new value for {@code key}, if it exists. If non-null,
     *     this removal was caused by a {@link #put}. Otherwise it was caused by
     *     an eviction or a {@link #remove}.
     */
    protected void entryRemoved(boolean evicted, String key, T oldValue, T newValue) {}

    private int safeSizeOf(String key, T value) {
        int result = sizeOf(key, value);
        if (result < 0) {
            throw new IllegalStateException("Negative size: " + key + "=" + value);
        }
        return result;
    }

    /**
     * Returns the size of the entry for {@code key} and {@code value} in
     * user-defined units.  The default implementation returns 1 so that size
     * is the number of entries and max size is the maximum number of entries.
     *
     * <p>An entry's size must not change while it is in the cache.
     */
    protected int sizeOf(String key, T value) {
        return 1;
    }

    /**
     * Clear the cache, calling {@link #entryRemoved} on each removed entry.
     */
    public final void evictAll() {
        trimToSize(-1, null); // -1 will evict 0-sized elements
    }

    /**
     * For caches that do not override {@link #sizeOf}, this returns the number
     * of entries in the cache. For all other caches, this returns the sum of
     * the sizes of the entries in this cache.
     */
    public synchronized final int size() {
        return (int) Math.min(size, Integer.MAX_VALUE);
    }

    public final long diagnosticSize() {
        return size;
    }

    /**
     * For caches that do not override {@link #sizeOf}, this returns the maximum
     * number of entries in the cache. For all other caches, this returns the
     * maximum sum of the sizes of the entries in this cache.
     */
    public synchronized final int maxSize() {
        return maxSize;
    }

    public synchronized final Set<Map.Entry<String, T>> entrySet() {
        Set<Map.Entry<String, T>> entries = new LinkedHashSet<>();
        for (Map.Entry<String, CacheEntry<T>> entry : map.entrySet()) {
            entries.add(new AbstractMap.SimpleImmutableEntry<>(entry.getKey(), entry.getValue().value));
        }
        return entries;
    }
}
