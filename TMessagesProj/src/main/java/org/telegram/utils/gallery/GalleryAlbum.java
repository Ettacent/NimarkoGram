package org.telegram.utils.gallery;

public final class GalleryAlbum {

    public static final int KIND_ALL_MEDIA = 0;
    public static final int KIND_ALL_PHOTOS = 1;
    public static final int KIND_ALL_VIDEOS = 2;
    public static final int KIND_BUCKET_MEDIA = 3;
    public static final int KIND_BUCKET_PHOTOS = 4;

    public final int kind;
    public final int bucketId;
    public final String name;
    public final GalleryItem cover;
    public final GalleryItem[] items;

    public GalleryAlbum(int kind, int bucketId, String name, GalleryItem cover, GalleryItem[] items) {
        this.kind = kind;
        this.bucketId = bucketId;
        this.name = name;
        this.cover = cover;
        this.items = items;
    }

    public boolean videoOnly() {
        return kind == KIND_ALL_VIDEOS;
    }

    public boolean sameAlbum(GalleryAlbum other) {
        return other != null && kind == other.kind && bucketId == other.bucketId;
    }

    public int size() {
        return items.length;
    }
}
