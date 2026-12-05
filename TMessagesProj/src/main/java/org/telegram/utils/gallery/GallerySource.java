package org.telegram.utils.gallery;

import java.util.Map;

public interface GallerySource {

    final class Rows {
        public final GalleryItem[] photos;
        public final GalleryItem[] videos;
        public final Map<Integer, String> bucketNames;

        public Rows(GalleryItem[] photos, GalleryItem[] videos, Map<Integer, String> bucketNames) {
            this.photos = photos;
            this.videos = videos;
            this.bucketNames = bucketNames;
        }
    }

    final class SyncState {
        public final String database;
        public final long generation;

        public SyncState(String database, long generation) {
            this.database = database;
            this.generation = generation;
        }

        public boolean sameDatabase(SyncState other) {
            return other != null && database.equals(other.database);
        }
    }

    boolean canRead();

    SyncState syncState() throws Exception;

    Rows queryAll() throws Exception;

    Rows queryModifiedSince(long generation) throws Exception;

    long[] queryKeys() throws Exception;

    Rows queryByKeys(long[] keys) throws Exception;
}
