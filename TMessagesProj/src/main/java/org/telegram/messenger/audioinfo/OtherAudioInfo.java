/* Modifications Copyright (C) 2026 Ettacent */

package org.telegram.messenger.audioinfo;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;

import org.telegram.messenger.FileLog;

import java.io.File;

public class OtherAudioInfo extends AudioInfo {

    private static final int MAX_COVER_SIZE = 1024;
    private static final int SMALL_COVER_SIZE = 120;

    private final MediaMetadataRetriever r;
    public boolean failed;

    public OtherAudioInfo(File file) {
        r = new MediaMetadataRetriever();
        try {
            r.setDataSource(file.getAbsolutePath());

            brand = "OTHER";
            version = "0";

            duration = getLong(MediaMetadataRetriever.METADATA_KEY_DURATION);
            title = getString(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artist = getString(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            albumArtist = getString(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            album = getString(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            year = getShort(MediaMetadataRetriever.METADATA_KEY_YEAR);
            genre = getString(MediaMetadataRetriever.METADATA_KEY_GENRE);
            track = getShort(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER);
            tracks = getShort(MediaMetadataRetriever.METADATA_KEY_NUM_TRACKS);
            disc = getShort(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER);
            composer = getString(MediaMetadataRetriever.METADATA_KEY_COMPOSER);
            readCover();

        } catch (Exception e) {
            failed = true;
            FileLog.e(e);
        }

        try {
            if (r != null) {
                r.close();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private void readCover() {
        try {
            byte[] bytes = r.getEmbeddedPicture();
            if (bytes == null || bytes.length == 0) {
                return;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (options.outWidth <= 0 || options.outHeight <= 0) {
                return;
            }
            int size = Math.max(options.outWidth, options.outHeight);
            options.inSampleSize = 1;
            while ((long) MAX_COVER_SIZE * options.inSampleSize < size) {
                options.inSampleSize *= 2;
            }
            options.inJustDecodeBounds = false;
            cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (cover != null) {
                smallCover = cover;
                int coverSize = Math.max(cover.getWidth(), cover.getHeight());
                if (coverSize > SMALL_COVER_SIZE) {
                    float scale = SMALL_COVER_SIZE / (float) coverSize;
                    smallCover = Bitmap.createScaledBitmap(cover,
                            Math.max(1, Math.round(cover.getWidth() * scale)),
                            Math.max(1, Math.round(cover.getHeight() * scale)), true);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    private String getString(int key) {
        try {
            return r.extractMetadata(key);
        } catch (Exception ignore) {}
        return null;
    }

    private short getShort(int key) {
        try {
            return Short.parseShort(r.extractMetadata(key));
        } catch (Exception ignore) {}
        return 0;
    }

    private long getLong(int key) {
        try {
            return Long.parseLong(r.extractMetadata(key));
        } catch (Exception ignore) {}
        return 0;
    }

}
