package com.gck.moodtunes;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads a song's embedded album art off the main thread and caches it in
 * memory, so scrolling the song list stays smooth. Falls back to null
 * (caller shows the generic note icon) when a file has no embedded art.
 */
public class AlbumArtLoader {

    public interface Callback {
        void onLoaded(Bitmap bitmap);
    }

    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final LruCache<Long, Bitmap> CACHE = new LruCache<Long, Bitmap>(64) {
        @Override
        protected int sizeOf(Long key, Bitmap value) {
            return value.getByteCount() / 1024;
        }
    };

    /** Sentinel stored when a song has no embedded art, so we don't re-decode it every bind. */
    private static final Bitmap NO_ART = Bitmap.createBitmap(1, 1, Bitmap.Config.ALPHA_8);

    public static void load(Context context, Song song, Callback callback) {
        Bitmap cached = CACHE.get(song.getId());
        if (cached != null) {
            callback.onLoaded(cached == NO_ART ? null : cached);
            return;
        }

        EXECUTOR.execute(() -> {
            Bitmap art = decode(song.getPath());
            CACHE.put(song.getId(), art == null ? NO_ART : art);
            MAIN.post(() -> callback.onLoaded(art));
        });
    }

    private static Bitmap decode(String path) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(path);
            byte[] artBytes = retriever.getEmbeddedPicture();
            if (artBytes == null) return null;
            return BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length);
        } catch (Exception e) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Exception ignored) {
            }
        }
    }
}
